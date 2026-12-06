package com.cinecam.app;

import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * Avisos de qualidade que aparecem SÓ na tela do celular (não entram na live nem na gravação):
 * imagem sem foco (perdendo definição), ruído por falta de luz, ruído de fundo e estouro no áudio.
 */
public class QualityWatch {
  final MainActivity a;
  LinearLayout banner;
  TextView msg;
  boolean running = false;
  android.os.HandlerThread thread;
  android.os.Handler bg;
  Bitmap frame;
  long snoozeUntil = 0;

  // imagem
  volatile double sharpPeak = 0;
  volatile int blurCount = 0, darkCount = 0, noiseCount = 0;
  volatile boolean blur = false, dark = false, isoNoise = false;
  volatile int isoNow = 0;

  // áudio
  volatile float floorMin = 0f, noiseFloor = -90f;
  volatile long floorWindowStart = 0, clipUntil = 0;
  volatile int noisyWindows = 0;
  volatile boolean audioNoise = false;

  QualityWatch(MainActivity a) { this.a = a; }

  boolean enabled() { return a.pb("qwarn", true); }

  /** Faixa de aviso por cima da imagem da câmera (só no celular). */
  View buildBanner() {
    banner = new LinearLayout(a);
    banner.setOrientation(LinearLayout.VERTICAL);
    banner.setBackground(a.round(0xE6301A05, 10));
    banner.setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(8));
    msg = a.text("", 13, 0xFFFFD27A);
    msg.setTypeface(Typeface.DEFAULT_BOLD);
    banner.addView(msg);
    TextView only = a.text("só você vê · não aparece na live · toque para ocultar", 10, 0xB3FFFFFF);
    only.setPadding(0, a.dp(2), 0, 0);
    banner.addView(only);
    banner.setVisibility(View.GONE);
    banner.setOnClickListener(v -> { snoozeUntil = SystemClock.uptimeMillis() + 60_000; refresh(); });
    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
    lp.topMargin = a.dp(176); lp.leftMargin = a.dp(16); lp.rightMargin = a.dp(16);
    banner.setLayoutParams(lp);
    return banner;
  }

  void start() {
    if (running) return;
    running = true;
    if (thread == null) { thread = new android.os.HandlerThread("jd-quality"); thread.start(); bg = new android.os.Handler(thread.getLooper()); }
    a.ui.removeCallbacks(tick);
    a.ui.postDelayed(tick, 1500);
  }

  final Runnable tick = new Runnable() {
    @Override public void run() {
      if (!running) return;
      try { sample(); } catch (Throwable ignored) { }
      refresh();
      a.ui.postDelayed(this, 700);
    }
  };

  /** Copia um quadro pequeno da tela da câmera para medir nitidez e luz. */
  void sample() {
    if (!enabled() || a.surface == null || !a.surfaceReady || a.surface.getWidth() <= 0) return;
    if (!LiveStudio.hasCam(a.studio.scene())) { blur = false; dark = false; isoNoise = false; return; }
    if (!a.surface.getHolder().getSurface().isValid()) return;
    boolean v = a.surface.getHeight() >= a.surface.getWidth();
    int w = v ? 180 : 320, h = v ? 320 : 180;
    if (frame == null || frame.getWidth() != w) frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    final Bitmap b = frame;
    android.view.PixelCopy.request(a.surface, b, res -> { if (res == android.view.PixelCopy.SUCCESS) analyze(b); }, bg);
  }

  void analyze(Bitmap b) {
    int w = b.getWidth(), h = b.getHeight();
    int[] px = new int[w * h];
    b.getPixels(px, 0, w, 0, 0, w, h);
    // só o miolo da imagem (fora das bordas, faixas pretas e textos de rodapé)
    int x0 = w / 4, x1 = w * 3 / 4, y0 = h / 4, y1 = h * 3 / 4;
    int rw = x1 - x0, rh = y1 - y0;
    float[] y = new float[rw * rh];
    double sum = 0;
    for (int j = 0; j < rh; j++) for (int i = 0; i < rw; i++) {
      int c = px[(y0 + j) * w + x0 + i];
      float lum = 0.2126f * ((c >> 16) & 0xFF) + 0.7152f * ((c >> 8) & 0xFF) + 0.0722f * (c & 0xFF);
      y[j * rw + i] = lum; sum += lum;
    }
    double mean = sum / y.length, var = 0, lap = 0;
    int n = 0;
    for (int j = 1; j < rh - 1; j++) for (int i = 1; i < rw - 1; i++) {
      int k = j * rw + i;
      double d = y[k] - mean; var += d * d;
      double l = 4 * y[k] - y[k - 1] - y[k + 1] - y[k - rw] - y[k + rw];
      lap += l * l; n++;
    }
    if (n == 0) return;
    var /= n; lap /= n;

    // nitidez: compara com a melhor nitidez recente (a cena muda, então a referência vai baixando devagar)
    boolean flat = var < 60;   // parede lisa / tela escura: não dá para julgar o foco
    sharpPeak = Math.max(sharpPeak * 0.996, lap);
    if (!flat && sharpPeak > 25) {
      boolean soft = lap < sharpPeak * 0.28 || lap / (var + 1) < 0.03;
      if (soft) blurCount++; else if (lap > sharpPeak * 0.4) blurCount = 0;
      blur = blurCount >= 3;
    } else { blurCount = 0; blur = false; }

    // ruído na imagem: pouca luz e ISO alto
    Integer iso = a.lastIso;
    isoNow = iso == null ? 0 : iso;
    if (isoNow >= 1600) noiseCount++; else noiseCount = 0;
    isoNoise = noiseCount >= 3;
    if (mean < 30) darkCount++; else darkCount = 0;
    dark = darkCount >= 3 && !isoNoise;
  }

  /** Chamado com o som do microfone (PCM 16 bits). gainDb = ganho ainda não aplicado. */
  void audio(byte[] pcm, int len, float gainDb) {
    if (!enabled() || len < 4) return;
    double acc = 0; int peak = 0, count = 0;
    for (int i = 0; i + 1 < len; i += 2) {
      int s = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8));
      acc += (double) s * s; peak = Math.max(peak, Math.abs(s)); count++;
    }
    if (count == 0) return;
    double rms = Math.sqrt(acc / count);
    float db = rms <= 1 ? -90f : (float) (20 * Math.log10(rms / 32768.0)) + gainDb;
    float pdb = peak <= 0 ? -90f : (float) (20 * Math.log10(peak / 32768.0)) + gainDb;
    long now = SystemClock.uptimeMillis();
    if (pdb > -0.5f) clipUntil = now + 2500;
    // nível mais baixo de cada janela de 4 s = ruído de fundo (chiado, zumbido, ventilador)
    if (floorWindowStart == 0) { floorWindowStart = now; floorMin = db; }
    floorMin = Math.min(floorMin, db);
    if (now - floorWindowStart > 4000) {
      noiseFloor = floorMin;
      if (noiseFloor > -46f) noisyWindows++; else noisyWindows = 0;
      audioNoise = noisyWindows >= 2;
      floorWindowStart = now; floorMin = db;
    }
  }

  void refresh() {
    if (banner == null) return;
    ArrayList<String> out = new ArrayList<>();
    if (enabled() && SystemClock.uptimeMillis() > snoozeUntil) {
      if (blur) out.add("⚠ Imagem perdendo definição (sem foco) — toque na tela no rosto para focar");
      if (isoNoise) out.add("⚠ Ruído na imagem (ISO " + isoNow + ") — falta luz: acenda mais luz ou diminua o fps");
      else if (dark) out.add("⚠ Imagem escura — pode aparecer granulado/ruído");
      if (SystemClock.uptimeMillis() < clipUntil) out.add("⚠ Áudio estourando — baixe o ganho do microfone");
      if (audioNoise) out.add("⚠ Ruído de fundo no áudio (" + Math.round(noiseFloor) + " dB) — chiado/zumbido: afaste de ventilador ou ligue a redução de ruído");
    }
    if (out.isEmpty()) { banner.setVisibility(View.GONE); return; }
    msg.setText(android.text.TextUtils.join("\n", out));
    banner.setVisibility(View.VISIBLE);
  }
}
