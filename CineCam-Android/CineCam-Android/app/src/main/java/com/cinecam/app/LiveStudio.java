package com.cinecam.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import com.pedro.encoder.input.gl.render.filters.OverlayFilterRender;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.HashMap;

/**
 * Estúdio ao vivo no estilo OBS: cenas com câmera, capa (imagem/cor de fundo), textos e imagens por cima.
 * A cena ativa é montada numa imagem e desenhada sobre o vídeo (vai para a live e para a gravação).
 */
public class LiveStudio {
  static final int REQ_IMG = 3;
  static final String[] POS_NAMES = {"↖", "↑", "↗", "←", "•", "→", "↙", "↓", "↘"};
  static final int[] TEXT_COLORS = {Color.WHITE, 0xFF111111, 0xFFFFC21A, 0xFFFF2D2D, 0xFF2F8CFF, 0xFF3DDC84};
  static final int[] BOX_COLORS = {0x00000000, 0xC0000000, 0xE6FF2D2D, 0xE62F8CFF, 0xE6FFFFFF, 0xE6FFB020};
  static final String[] BOX_NAMES = {"Sem fundo", "Preto", "Vermelho", "Azul", "Branco", "Laranja"};
  static final int[] BG_COLORS = {0xFF0B0F17, 0xFF000000, 0xFF14213D, 0xFF3A0D12, 0xFF0F2E1F, 0xFF2B1A47};

  final MainActivity a;
  OverlayFilterRender filter;
  JSONObject data;
  int editing = -1;               // camada sendo editada (para a imagem escolhida)
  String pickTarget = "layer";    // "layer" ou "bg"
  final HashMap<String, Bitmap> cache = new HashMap<>();
  LinearLayout bar;               // barra de cenas na tela da câmera
  LinearLayout section;           // seção no painel "Ao vivo"
  ImageView previewView;
  // edição com o dedo na prévia: arrastar move, pinça aumenta/diminui
  final java.util.ArrayList<RectF> rects = new java.util.ArrayList<>();
  int sel = -1;                   // camada selecionada (-2 = capa)
  float downX, downY, startFx, startFy, startDist, startSize;
  long lastApply = 0;

  LiveStudio(MainActivity a) { this.a = a; }

  // ------------------------------------------------------------------ dados
  JSONObject data() {
    if (data != null) return data;
    try {
      String s = a.ps("studio", "");
      if (!s.isEmpty()) { data = new JSONObject(s); return data; }
    } catch (Throwable ignored) { }
    data = defaults();
    return data;
  }

  static JSONObject text(String t, int pos, float size, int color, int box) throws Exception {
    return new JSONObject().put("t", "text").put("txt", t).put("pos", pos).put("size", size).put("color", color).put("box", box).put("on", true);
  }

  static JSONObject defaults() {
    try {
      JSONArray sc = new JSONArray();
      sc.put(new JSONObject().put("name", "Câmera").put("cam", true).put("bg", 0xFF0B0F17).put("bgImg", "").put("layers", new JSONArray()));
      sc.put(new JSONObject().put("name", "Câmera + título").put("cam", true).put("bg", 0xFF0B0F17).put("bgImg", "").put("layers", new JSONArray()
          .put(text("Seja bem-vindo à nossa live", 9, 4.2f, Color.WHITE, 0xC0000000))
          .put(text("AO VIVO", 2, 3.2f, Color.WHITE, 0xE6FF2D2D))));
      sc.put(new JSONObject().put("name", "Capa: já vai começar").put("cam", false).put("bg", 0xFF0B0F17).put("bgImg", "").put("layers", new JSONArray()
          .put(text("A live já vai começar", 4, 6.5f, Color.WHITE, 0))
          .put(text("Fique com a gente", 7, 3.6f, 0xFFFFC21A, 0))));
      sc.put(new JSONObject().put("name", "Intervalo").put("cam", false).put("bg", 0xFF14213D).put("bgImg", "").put("layers", new JSONArray()
          .put(text("Voltamos já", 4, 7f, Color.WHITE, 0))));
      sc.put(new JSONObject().put("name", "Encerramento").put("cam", false).put("bg", 0xFF000000).put("bgImg", "").put("layers", new JSONArray()
          .put(text("Obrigado por assistir!", 4, 6.5f, Color.WHITE, 0))
          .put(text("Deus abençoe", 7, 3.6f, 0xFFFFC21A, 0))));
      return new JSONObject().put("active", 0).put("scenes", sc);
    } catch (Throwable e) { return new JSONObject(); }
  }

  void save() { a.put("studio", data().toString()); }

  JSONArray scenes() { return data().optJSONArray("scenes"); }
  int active() { return Math.max(0, Math.min(scenes().length() - 1, data().optInt("active", 0))); }
  JSONObject scene() { return scenes().optJSONObject(active()); }
  JSONArray layers() { return scene().optJSONArray("layers"); }

  // ------------------------------------------------------------------ desenho
  void attach(OverlayFilterRender f) { filter = f; apply(); }

  int[] frameSize() {
    int w = filter != null ? filter.getFrameWidth() : 0, h = filter != null ? filter.getFrameHeight() : 0;
    if (w <= 0 || h <= 0) { w = a.vert() ? 1080 : 1920; h = a.vert() ? 1920 : 1080; }
    float k = 1280f / Math.max(w, h);
    if (k < 1f) { w = Math.round(w * k); h = Math.round(h * k); }
    return new int[]{w & ~1, h & ~1};
  }

  /** Manda a cena ativa para o vídeo. */
  void apply() {
    try {
      JSONObject s = scene();
      boolean cam = s.optBoolean("cam", true);
      boolean empty = cam && layers().length() == 0;
      int[] fs = frameSize();
      Bitmap b = empty ? null : compose(s, fs[0], fs[1], false);
      if (filter != null) filter.setOverlay(b, cam);
      if (previewView != null) previewView.setImageBitmap(compose(s, fs[0], fs[1], true));
    } catch (Throwable ignored) { }
    // na primeira vez o tamanho real do quadro ainda não é conhecido: refaz quando o vídeo já estiver rodando
    if (filter != null && filter.getFrameWidth() == 0) a.ui.postDelayed(() -> { if (filter != null && filter.getFrameWidth() > 0) apply(); }, 1500);
    refreshBar();
  }

  Bitmap image(String path, int maxSide) {
    if (path == null || path.isEmpty()) return null;
    Bitmap b = cache.get(path);
    if (b != null) return b;
    try {
      BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
      BitmapFactory.decodeFile(path, o);
      int ss = 1; while (Math.max(o.outWidth, o.outHeight) / ss > maxSide * 2) ss *= 2;
      o = new BitmapFactory.Options(); o.inSampleSize = ss;
      b = BitmapFactory.decodeFile(path, o);
      if (b != null) cache.put(path, b);
    } catch (Throwable ignored) { }
    return b;
  }

  Bitmap compose(JSONObject s, int W, int H, boolean forPreview) {
    Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(out);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    boolean cam = s.optBoolean("cam", true);
    if (!cam) {
      c.drawColor(s.optInt("bg", 0xFF0B0F17));
      Bitmap bg = image(s.optString("bgImg", ""), Math.max(W, H));
      if (bg != null) {   // capa preenchendo a tela (corta as sobras)
        float k = Math.max((float) W / bg.getWidth(), (float) H / bg.getHeight()) * (float) s.optDouble("bgZ", 1);
        int dw = Math.round(bg.getWidth() * k), dh = Math.round(bg.getHeight() * k);
        int cx = Math.round(W / 2f + (float) s.optDouble("bgX", 0) * W), cy = Math.round(H / 2f + (float) s.optDouble("bgY", 0) * H);
        c.drawBitmap(bg, null, new Rect(cx - dw / 2, cy - dh / 2, cx + dw / 2, cy + dh / 2), p);
      }
    } else if (forPreview) {
      p.setShader(new LinearGradient(0, 0, W, H, 0xFF2A3446, 0xFF121722, Shader.TileMode.CLAMP));
      c.drawRect(0, 0, W, H, p); p.setShader(null);
      p.setColor(0x66FFFFFF); p.setTextSize(Math.min(W, H) * 0.07f); p.setTextAlign(Paint.Align.CENTER); p.setTypeface(Typeface.DEFAULT_BOLD);
      c.drawText("CÂMERA", W / 2f, H / 2f, p); p.setTextAlign(Paint.Align.LEFT);
    }
    JSONArray ls = s.optJSONArray("layers");
    if (forPreview) rects.clear();
    if (ls == null) return out;
    float m = Math.min(W, H) * 0.045f;
    for (int i = 0; i < ls.length(); i++) {
      JSONObject l = ls.optJSONObject(i);
      RectF r = null;
      if (l != null && l.optBoolean("on", true)) {
        int pos = l.optInt("pos", 4);
        if ("img".equals(l.optString("t"))) {
          Bitmap b = image(l.optString("path"), Math.max(W, H));
          if (b != null) {
            float ew = W * (float) l.optDouble("scale", 25) / 100f, eh = ew * b.getHeight() / b.getWidth();
            if (eh > H) { eh = H; ew = eh * b.getWidth() / b.getHeight(); }
            float[] xy = l.has("fx") ? new float[]{(float) l.optDouble("fx") * W - ew / 2f, (float) l.optDouble("fy") * H - eh / 2f} : place(pos, ew, eh, W, H, m);
            p.setAlpha(Math.round(255 * l.optInt("alpha", 100) / 100f));
            r = new RectF(xy[0], xy[1], xy[0] + ew, xy[1] + eh);
            c.drawBitmap(b, null, r, p);
            p.setAlpha(255);
          }
        } else {
          r = drawText(c, p, l, W, H, m);
        }
      }
      if (forPreview) {
        rects.add(r);
        if (r != null && i == sel) {   // contorno da camada selecionada
          Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG); sp.setStyle(Paint.Style.STROKE); sp.setStrokeWidth(Math.max(2f, W / 300f));
          sp.setColor(Views.BLUE); sp.setPathEffect(new android.graphics.DashPathEffect(new float[]{W / 60f, W / 90f}, 0));
          c.drawRect(r, sp);
        }
      }
    }
    return out;
  }

  static float[] place(int pos, float ew, float eh, int W, int H, float m) {
    int col = pos % 3, row = Math.min(2, pos / 3);
    float x = col == 0 ? m : col == 1 ? (W - ew) / 2f : W - ew - m;
    float y = row == 0 ? m : row == 1 ? (H - eh) / 2f : H - eh - m;
    return new float[]{x, y};
  }

  RectF drawText(Canvas c, Paint p, JSONObject l, int W, int H, float m) {
    String txt = l.optString("txt", "");
    if (txt.trim().isEmpty()) return null;
    int pos = l.optInt("pos", 4);
    float size = H * (float) l.optDouble("size", 5) / 100f;
    if (W < H) size = W * (float) l.optDouble("size", 5) / 56f;   // vertical: proporcional à largura
    p.setTextSize(size); p.setTypeface(Typeface.create("sans-serif", Typeface.BOLD)); p.setColor(l.optInt("color", Color.WHITE));
    String[] lines = txt.split("\n");
    float lw = 0; for (String s : lines) lw = Math.max(lw, p.measureText(s));
    Paint.FontMetrics fm = p.getFontMetrics();
    float lh = fm.descent - fm.ascent, pad = size * 0.45f;
    int box = l.optInt("box", 0);
    if (pos == 9) {   // faixa inferior (lower third)
      float bh = lh * lines.length + pad * 2, top = H - bh - m * 2.2f;
      float bw = Math.min(W - 2 * m, lw + pad * 3.2f), left = m;
      if (l.has("fx")) { left = (float) l.optDouble("fx") * W - bw / 2f; top = (float) l.optDouble("fy") * H - bh / 2f; }
      Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
      bp.setColor(box == 0 ? 0xC0000000 : box);
      RectF r = new RectF(left, top, left + bw, top + bh);
      c.drawRoundRect(r, size * 0.25f, size * 0.25f, bp);
      bp.setColor(Views.ACC);
      c.drawRect(left, top, left + size * 0.22f, top + bh, bp);
      float y = top + pad - fm.ascent;
      for (String s : lines) { c.drawText(s, left + pad * 1.6f, y, p); y += lh; }
      return r;
    }
    float ew = lw + (box != 0 ? pad * 2 : 0), eh = lh * lines.length + (box != 0 ? pad * 1.4f : 0);
    float[] xy = l.has("fx") ? new float[]{(float) l.optDouble("fx") * W - ew / 2f, (float) l.optDouble("fy") * H - eh / 2f} : place(pos, ew, eh, W, H, m);
    if (box != 0) {
      Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG); bp.setColor(box);
      c.drawRoundRect(new RectF(xy[0], xy[1], xy[0] + ew, xy[1] + eh), size * 0.3f, size * 0.3f, bp);
    } else {
      p.setShadowLayer(size * 0.12f, 0, size * 0.05f, 0xAA000000);
    }
    float y = xy[1] + (box != 0 ? pad * 0.7f : 0) - fm.ascent;
    int col = pos % 3;
    for (String s : lines) {
      float sw = p.measureText(s);
      float x = col == 0 ? xy[0] + (box != 0 ? pad : 0) : col == 1 ? xy[0] + (ew - sw) / 2f : xy[0] + ew - sw - (box != 0 ? pad : 0);
      c.drawText(s, x, y, p); y += lh;
    }
    p.clearShadowLayer();
    return new RectF(xy[0], xy[1], xy[0] + ew, xy[1] + eh);
  }

  // ------------------------------------------------------------------ troca de cena
  void setActive(int i) {
    sel = -1;
    try { data().put("active", i); } catch (Throwable ignored) { }
    save(); apply();
    if (section != null) build(section);
  }

  /** Volta para a primeira cena ("Câmera"): usada ao abrir o app e ao encerrar a live. */
  void resetToCamera() { if (active() != 0) setActive(0); }

  /** Barra de cenas por cima da câmera (aparece durante a live ou quando uma cena diferente de "Câmera" está no ar). */
  View buildBar() {
    HorizontalScrollView hs = new HorizontalScrollView(a);
    hs.setHorizontalScrollBarEnabled(false);
    bar = new LinearLayout(a); bar.setGravity(Gravity.CENTER_VERTICAL); bar.setPadding(a.dp(10), 0, a.dp(10), 0);
    hs.addView(bar);
    refreshBar();
    return hs;
  }

  void refreshBar() {
    if (bar == null) return;
    bar.removeAllViews();
    boolean show = a.isLive() || active() != 0;
    ((View) bar.getParent()).setVisibility(show ? View.VISIBLE : View.GONE);
    if (!show) return;
    JSONArray sc = scenes();
    for (int i = 0; i < sc.length(); i++) {
      final int ix = i;
      TextView t = a.chip(sc.optJSONObject(i).optString("name"), i == active());
      if (i == active()) t.setBackground(a.round(0xE6FF2D2D, 8));
      else t.setBackground(a.round(0xB31F2736, 8));
      t.setOnClickListener(v -> setActive(ix));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.rightMargin = a.dp(6);
      bar.addView(t, lp);
    }
  }

  // ------------------------------------------------------------------ painel do estúdio (aba Ao vivo)
  void build(LinearLayout p) {
    section = p;
    p.removeAllViews();
    try { buildInner(p); } catch (Throwable e) { p.addView(a.text("Erro no estúdio: " + e.getMessage(), 12, MainActivity.REC)); }
  }

  void buildInner(LinearLayout p) throws Exception {
    TextView h = a.text("Estúdio · cenas", 15, MainActivity.INK); h.setTypeface(Typeface.DEFAULT_BOLD); h.setPadding(a.dp(2), a.dp(20), 0, a.dp(4));
    p.addView(h);
    TextView sub = a.text("Como no OBS: monte cenas com textos, imagens e capa. Toque numa cena para colocá-la no ar.", 11, MainActivity.DIM);
    sub.setPadding(a.dp(2), 0, 0, a.dp(8)); p.addView(sub);

    // pré-visualização da cena
    int[] fs = frameSize();
    previewView = new ImageView(a);
    previewView.setScaleType(ImageView.ScaleType.FIT_CENTER);
    previewView.setBackground(a.round(0xFF000000, 10));
    previewView.setImageBitmap(compose(scene(), fs[0], fs[1], true));
    int sw = a.getResources().getDisplayMetrics().widthPixels - a.dp(32);
    int ph = fs[1] > fs[0] ? Math.round(sw * 0.55f * fs[1] / fs[0]) : Math.round(sw * (float) fs[1] / fs[0]);
    p.addView(previewView, new LinearLayout.LayoutParams(-1, ph));
    previewView.setOnTouchListener(this::onPreviewTouch);
    TextView how = a.text("Na prévia: toque num texto/imagem e arraste para mudar de lugar · use dois dedos para aumentar ou diminuir" + (scene().optBoolean("cam", true) ? "" : " · sem nada selecionado, arraste/pinça ajusta a capa"), 10, MainActivity.DIM);
    how.setPadding(a.dp(2), a.dp(4), 0, 0); p.addView(how);

    // cenas
    LinearLayout row = new LinearLayout(a); row.setPadding(0, a.dp(10), 0, a.dp(4));
    JSONArray sc = scenes();
    for (int i = 0; i < sc.length(); i++) {
      final int ix = i;
      boolean on = i == active();
      LinearLayout card = a.vbox(); card.setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(8));
      card.setBackground(a.round(on ? 0xFF3A1216 : MainActivity.CARD, 10));
      TextView tag = a.text(on ? "● NO AR" : (sc.optJSONObject(i).optBoolean("cam", true) ? "câmera" : "capa"), 10, on ? MainActivity.REC : MainActivity.DIM);
      tag.setTypeface(Typeface.DEFAULT_BOLD);
      card.addView(tag);
      TextView n = a.text(sc.optJSONObject(i).optString("name"), 14, MainActivity.INK); n.setTypeface(Typeface.DEFAULT_BOLD);
      card.addView(n);
      card.setOnClickListener(v -> setActive(ix));
      card.setOnLongClickListener(v -> { sceneMenu(ix); return true; });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.rightMargin = a.dp(8);
      row.addView(card, lp);
    }
    TextView add = a.chip("+ Cena", false);
    add.setOnClickListener(v -> addScene());
    row.addView(add);
    HorizontalScrollView hs = new HorizontalScrollView(a); hs.setHorizontalScrollBarEnabled(false); hs.addView(row);
    p.addView(hs);
    TextView hint = a.text("Segure uma cena para renomear, duplicar ou apagar.", 10, MainActivity.DIM); p.addView(hint);

    // fontes da cena ativa
    JSONObject s = scene();
    TextView ft = a.text("Fontes da cena \"" + s.optString("name") + "\"", 14, MainActivity.INK);
    ft.setTypeface(Typeface.DEFAULT_BOLD); ft.setPadding(a.dp(2), a.dp(14), 0, a.dp(6)); p.addView(ft);

    LinearLayout box = a.vbox(); box.setBackground(a.round(MainActivity.CARD, 12)); box.setPadding(a.dp(12), a.dp(6), a.dp(12), a.dp(10));
    p.addView(box, new LinearLayout.LayoutParams(-1, -2));

    Switch camSw = new Switch(a); camSw.setText("Câmera na cena"); camSw.setTextColor(MainActivity.INK); camSw.setTextSize(15);
    camSw.setChecked(s.optBoolean("cam", true));
    camSw.setOnCheckedChangeListener((v, on) -> { try { s.put("cam", on); } catch (Throwable ignored) { } save(); apply(); build(section); });
    box.addView(camSw);

    if (!s.optBoolean("cam", true)) {
      TextView bl = a.text("Capa / fundo", 12, MainActivity.DIM); bl.setPadding(0, a.dp(8), 0, a.dp(4)); box.addView(bl);
      LinearLayout bgr = new LinearLayout(a); bgr.setGravity(Gravity.CENTER_VERTICAL);
      TextView img = a.chip(s.optString("bgImg", "").isEmpty() ? "Escolher imagem de capa" : "Trocar capa", false);
      img.setOnClickListener(v -> pickImage("bg"));
      bgr.addView(img);
      if (!s.optString("bgImg", "").isEmpty()) {
        TextView rm = a.chip("Tirar", false);
        rm.setOnClickListener(v -> { try { s.put("bgImg", ""); } catch (Throwable ignored) { } save(); apply(); build(section); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.leftMargin = a.dp(6); bgr.addView(rm, lp);
      }
      for (int col : BG_COLORS) {
        View sw2 = new View(a); sw2.setBackground(a.round(col, 6));
        if (s.optInt("bg") == col) { android.graphics.drawable.GradientDrawable g = a.round(col, 6); g.setStroke(a.dp(2), Color.WHITE); sw2.setBackground(g); }
        sw2.setOnClickListener(v -> { try { s.put("bg", col); } catch (Throwable ignored) { } save(); apply(); build(section); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.dp(30), a.dp(30)); lp.leftMargin = a.dp(6); bgr.addView(sw2, lp);
      }
      HorizontalScrollView bhs = new HorizontalScrollView(a); bhs.setHorizontalScrollBarEnabled(false); bhs.addView(bgr); box.addView(bhs);
    }

    JSONArray ls = layers();
    for (int i = 0; i < ls.length(); i++) {
      final int ix = i;
      JSONObject l = ls.optJSONObject(i);
      LinearLayout r = new LinearLayout(a); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(0, a.dp(8), 0, 0);
      boolean isImg = "img".equals(l.optString("t"));
      String label = isImg ? "🖼  Imagem" : "T  " + l.optString("txt").replace("\n", " ");
      if (label.length() > 28) label = label.substring(0, 27) + "…";
      TextView name = a.text(label, 14, l.optBoolean("on", true) ? MainActivity.INK : MainActivity.DIM);
      name.setOnClickListener(v -> editLayer(ix));
      r.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
      r.addView(mini(l.optBoolean("on", true) ? "👁" : "—", () -> { try { l.put("on", !l.optBoolean("on", true)); } catch (Throwable ignored) { } save(); apply(); build(section); }));
      r.addView(mini("✎", () -> editLayer(ix)));
      r.addView(mini("↑", () -> { move(ix, -1); }));
      r.addView(mini("✕", () -> { ls.remove(ix); save(); apply(); build(section); }));
      box.addView(r);
    }
    if (ls.length() == 0) { TextView e = a.text("Nenhum texto ou imagem nesta cena.", 12, MainActivity.DIM); e.setPadding(0, a.dp(8), 0, 0); box.addView(e); }

    LinearLayout addr = new LinearLayout(a); addr.setPadding(0, a.dp(12), 0, 0);
    TextView at = a.chip("+ Texto", false);
    at.setOnClickListener(v -> {
      try { ls.put(text("Seu texto aqui", 9, 4.2f, Color.WHITE, 0xC0000000)); } catch (Throwable ignored) { }
      save(); apply(); build(section); editLayer(ls.length() - 1);
    });
    addr.addView(at);
    TextView ai = a.chip("+ Imagem / logo", false);
    ai.setOnClickListener(v -> pickImage("layer"));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.leftMargin = a.dp(8);
    addr.addView(ai, lp);
    box.addView(addr);
  }

  // ------------------------------------------------------------------ mover / redimensionar com o dedo
  float[] toFrame(float x, float y) {
    int[] fs = frameSize();
    float vw = previewView.getWidth(), vh = previewView.getHeight();
    float k = Math.min(vw / fs[0], vh / fs[1]);
    float dx = (vw - fs[0] * k) / 2f, dy = (vh - fs[1] * k) / 2f;
    return new float[]{(x - dx) / k, (y - dy) / k, fs[0], fs[1], k};
  }

  boolean onPreviewTouch(View v, android.view.MotionEvent e) {
    v.getParent().requestDisallowInterceptTouchEvent(true);
    try {
      JSONObject s = scene();
      JSONArray ls = layers();
      float[] f = toFrame(e.getX(), e.getY());
      float W = f[2], H = f[3];
      switch (e.getActionMasked()) {
        case android.view.MotionEvent.ACTION_DOWN: {
          sel = -1;
          for (int i = Math.min(rects.size(), ls.length()) - 1; i >= 0; i--) {
            RectF r = rects.get(i);
            if (r != null) { RectF hit = new RectF(r); hit.inset(-W * 0.02f, -H * 0.02f); if (hit.contains(f[0], f[1])) { sel = i; break; } }
          }
          if (sel == -1 && !s.optBoolean("cam", true) && !s.optString("bgImg", "").isEmpty()) sel = -2;
          downX = e.getX(); downY = e.getY();
          if (sel >= 0) {
            RectF r = rects.get(sel);
            startFx = r.centerX() / W; startFy = r.centerY() / H;
          } else if (sel == -2) {
            startFx = (float) s.optDouble("bgX", 0); startFy = (float) s.optDouble("bgY", 0);
          }
          refreshPreview();
          return true;
        }
        case android.view.MotionEvent.ACTION_POINTER_DOWN: {
          if (e.getPointerCount() >= 2) {
            startDist = dist(e);
            if (sel >= 0) {
              JSONObject l = ls.optJSONObject(sel);
              startSize = "img".equals(l.optString("t")) ? (float) l.optDouble("scale", 25) : (float) l.optDouble("size", 5);
            } else if (sel == -2) startSize = (float) s.optDouble("bgZ", 1);
          }
          return true;
        }
        case android.view.MotionEvent.ACTION_MOVE: {
          if (sel == -1) return true;
          if (e.getPointerCount() >= 2 && startDist > 10) {
            float k = dist(e) / startDist;
            if (sel >= 0) {
              JSONObject l = ls.optJSONObject(sel);
              if ("img".equals(l.optString("t"))) l.put("scale", Math.max(3, Math.min(100, startSize * k)));
              else l.put("size", Math.max(1, Math.min(20, startSize * k)));
            } else s.put("bgZ", Math.max(1, Math.min(5, startSize * k)));
          } else if (e.getPointerCount() == 1) {
            float ddx = (e.getX() - downX) / f[4] / W, ddy = (e.getY() - downY) / f[4] / H;
            if (sel >= 0) {
              JSONObject l = ls.optJSONObject(sel);
              l.put("fx", Math.max(0, Math.min(1, startFx + ddx)));
              l.put("fy", Math.max(0, Math.min(1, startFy + ddy)));
            } else {
              s.put("bgX", Math.max(-1, Math.min(1, startFx + ddx)));
              s.put("bgY", Math.max(-1, Math.min(1, startFy + ddy)));
            }
          }
          long now = android.os.SystemClock.uptimeMillis();
          if (now - lastApply > 45) { lastApply = now; apply(); }
          return true;
        }
        case android.view.MotionEvent.ACTION_POINTER_UP: {
          // ao tirar um dedo, recomeça o arraste de onde está
          int keep = e.getActionIndex() == 0 ? 1 : 0;
          downX = e.getX(keep); downY = e.getY(keep);
          if (sel >= 0 && sel < rects.size() && rects.get(sel) != null) { startFx = rects.get(sel).centerX() / W; startFy = rects.get(sel).centerY() / H; }
          else if (sel == -2) { startFx = (float) s.optDouble("bgX", 0); startFy = (float) s.optDouble("bgY", 0); }
          startDist = 0;
          return true;
        }
        case android.view.MotionEvent.ACTION_UP:
        case android.view.MotionEvent.ACTION_CANCEL: {
          startDist = 0;
          save(); apply();
          return true;
        }
      }
    } catch (Throwable ignored) { }
    return true;
  }

  static float dist(android.view.MotionEvent e) {
    float dx = e.getX(0) - e.getX(1), dy = e.getY(0) - e.getY(1);
    return (float) Math.sqrt(dx * dx + dy * dy);
  }

  void refreshPreview() {
    try { int[] fs = frameSize(); if (previewView != null) previewView.setImageBitmap(compose(scene(), fs[0], fs[1], true)); } catch (Throwable ignored) { }
  }

  TextView mini(String s, Runnable r) {
    TextView t = a.text(s, 16, MainActivity.INK); t.setGravity(Gravity.CENTER);
    t.setPadding(a.dp(10), a.dp(4), a.dp(10), a.dp(4));
    t.setOnClickListener(v -> r.run());
    return t;
  }

  void move(int ix, int d) {
    JSONArray ls = layers();
    int j = ix + d;
    if (j < 0 || j >= ls.length()) return;
    try { Object x = ls.get(ix); ls.put(ix, ls.get(j)); ls.put(j, x); } catch (Throwable ignored) { }
    save(); apply(); build(section);
  }

  void addScene() {
    try {
      JSONArray sc = scenes();
      sc.put(new JSONObject().put("name", "Cena " + (sc.length() + 1)).put("cam", true).put("bg", 0xFF0B0F17).put("bgImg", "").put("layers", new JSONArray()));
      data().put("active", sc.length() - 1);
    } catch (Throwable ignored) { }
    save(); apply(); build(section);
  }

  void sceneMenu(int ix) {
    String[] opts = {"Renomear", "Duplicar", "Apagar"};
    new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert).setTitle(scenes().optJSONObject(ix).optString("name"))
        .setItems(opts, (d, w) -> {
          try {
            JSONArray sc = scenes();
            if (w == 0) {
              EditText e = new EditText(a); e.setText(sc.optJSONObject(ix).optString("name")); e.setTextColor(Color.WHITE);
              new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert).setTitle("Nome da cena").setView(e)
                  .setPositiveButton("OK", (d2, w2) -> { try { sc.optJSONObject(ix).put("name", e.getText().toString().trim()); } catch (Throwable ignored) { } save(); apply(); build(section); })
                  .setNegativeButton("Cancelar", null).show();
            } else if (w == 1) {
              JSONObject copy = new JSONObject(sc.optJSONObject(ix).toString());
              copy.put("name", copy.optString("name") + " (cópia)");
              sc.put(copy); save(); apply(); build(section);
            } else {
              if (sc.length() <= 1) { a.toast("Precisa ter pelo menos uma cena."); return; }
              sc.remove(ix);
              data().put("active", 0); save(); apply(); build(section);
            }
          } catch (Throwable ignored) { }
        }).show();
  }

  // ------------------------------------------------------------------ edição de uma fonte
  void editLayer(int ix) {
    JSONArray ls = layers();
    JSONObject l = ls.optJSONObject(ix);
    if (l == null) return;
    boolean isImg = "img".equals(l.optString("t"));
    LinearLayout v = a.vbox(); v.setPadding(a.dp(18), a.dp(10), a.dp(18), a.dp(4));
    Runnable live = () -> apply();

    if (!isImg) {
      EditText e = new EditText(a);
      e.setText(l.optString("txt")); e.setTextColor(Color.WHITE); e.setHint("Texto (pode ter várias linhas)");
      e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
      e.addTextChangedListener(a.watcher(x -> { try { l.put("txt", e.getText().toString()); } catch (Throwable ignored) { } live.run(); }));
      v.addView(e);
      v.addView(label("Tamanho"));
      v.addView(seek(10, 140, (int) Math.round(l.optDouble("size", 5) * 10), x -> { try { l.put("size", x / 10.0); } catch (Throwable ignored) { } live.run(); }));
      v.addView(label("Cor do texto"));
      v.addView(colorRow(TEXT_COLORS, l.optInt("color", Color.WHITE), col -> { try { l.put("color", col); } catch (Throwable ignored) { } live.run(); }));
      v.addView(label("Fundo do texto"));
      LinearLayout br = new LinearLayout(a);
      for (int i = 0; i < BOX_COLORS.length; i++) {
        final int col = BOX_COLORS[i];
        TextView c = a.chip(BOX_NAMES[i], l.optInt("box", 0) == col);
        c.setOnClickListener(x -> { try { l.put("box", col); } catch (Throwable ignored) { } live.run(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.rightMargin = a.dp(6); br.addView(c, lp);
      }
      HorizontalScrollView bh = new HorizontalScrollView(a); bh.addView(br); v.addView(bh);
    } else {
      v.addView(label("Tamanho (% da largura)"));
      v.addView(seek(3, 100, (int) Math.round(l.optDouble("scale", 25)), x -> { try { l.put("scale", x); } catch (Throwable ignored) { } live.run(); }));
      v.addView(label("Transparência"));
      v.addView(seek(10, 100, l.optInt("alpha", 100), x -> { try { l.put("alpha", x); } catch (Throwable ignored) { } live.run(); }));
      TextView swap = a.chip("Trocar imagem", false);
      swap.setOnClickListener(x -> { editing = ix; pickImage("swap"); });
      v.addView(swap);
    }
    v.addView(label("Posição"));
    GridLayout g = new GridLayout(a); g.setColumnCount(isImg ? 3 : 4);
    int n = isImg ? 9 : 10;
    for (int i = 0; i < n; i++) {
      final int pos = i;
      TextView c = a.chip(i == 9 ? "Faixa" : POS_NAMES[i], l.optInt("pos", 4) == i);
      c.setOnClickListener(x -> { try { l.put("pos", pos); l.remove("fx"); l.remove("fy"); } catch (Throwable ignored) { } live.run(); });
      GridLayout.LayoutParams lp = new GridLayout.LayoutParams(); lp.setMargins(a.dp(3), a.dp(3), a.dp(3), a.dp(3)); lp.width = a.dp(i == 9 ? 70 : 52);
      g.addView(c, lp);
    }
    v.addView(g);
    android.widget.ScrollView sv = new android.widget.ScrollView(a); sv.addView(v);
    new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(isImg ? "Imagem" : "Texto").setView(sv)
        .setPositiveButton("Pronto", (d, w) -> { save(); apply(); build(section); })
        .setOnDismissListener(d -> { save(); apply(); if (section != null) build(section); })
        .show();
  }

  TextView label(String s) { TextView t = a.text(s, 12, MainActivity.DIM); t.setPadding(0, a.dp(12), 0, a.dp(4)); return t; }

  interface IntSet { void s(int v); }

  SeekBar seek(int min, int max, int cur, IntSet on) {
    SeekBar sb = new SeekBar(a); sb.setMax(max - min); sb.setProgress(Math.max(0, Math.min(max - min, cur - min)));
    sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      @Override public void onProgressChanged(SeekBar s, int p, boolean user) { if (user) on.s(p + min); }
      @Override public void onStartTrackingTouch(SeekBar s) { }
      @Override public void onStopTrackingTouch(SeekBar s) { }
    });
    return sb;
  }

  View colorRow(int[] cols, int cur, IntSet on) {
    LinearLayout r = new LinearLayout(a);
    for (int col : cols) {
      View sw = new View(a);
      android.graphics.drawable.GradientDrawable g = a.round(col, 16);
      g.setStroke(a.dp(col == cur ? 3 : 1), col == cur ? Views.BLUE : 0x55FFFFFF);
      sw.setBackground(g);
      sw.setOnClickListener(x -> on.s(col));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.dp(32), a.dp(32)); lp.rightMargin = a.dp(8); r.addView(sw, lp);
    }
    return r;
  }

  // ------------------------------------------------------------------ imagens
  void pickImage(String target) {
    pickTarget = target;
    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
    i.addCategory(Intent.CATEGORY_OPENABLE);
    i.setType("image/*");
    try { a.startActivityForResult(i, REQ_IMG); } catch (Throwable e) { a.toast("Não achei a galeria."); }
  }

  void onImagePicked(Uri u) {
    try {
      File dir = new File(a.getFilesDir(), "studio"); dir.mkdirs();
      File f = new File(dir, "img_" + System.currentTimeMillis() + ".png");
      Bitmap b;
      try (InputStream in = a.getContentResolver().openInputStream(u)) { b = BitmapFactory.decodeStream(in); }
      if (b == null) { a.toast("Não consegui abrir essa imagem."); return; }
      float k = 1920f / Math.max(b.getWidth(), b.getHeight());
      if (k < 1f) b = Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * k), Math.round(b.getHeight() * k), true);
      try (FileOutputStream out = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 100, out); }
      String path = f.getAbsolutePath();
      if ("bg".equals(pickTarget)) scene().put("bgImg", path);
      else if ("swap".equals(pickTarget) && editing >= 0 && editing < layers().length()) layers().optJSONObject(editing).put("path", path);
      else layers().put(new JSONObject().put("t", "img").put("path", path).put("pos", 2).put("scale", 22).put("alpha", 100).put("on", true));
      save(); apply(); if (section != null) build(section);
    } catch (Throwable e) {
      a.toast("Erro ao adicionar imagem: " + e.getMessage());
    }
  }
}
