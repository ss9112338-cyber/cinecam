package com.cinecam.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.widget.EditText;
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
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;

/**
 * Estúdio ao vivo no estilo OBS: cenas com câmera do celular, webcam USB ou capa;
 * vídeos, textos (com fontes e animações) e imagens por cima.
 * O que vai para a live é montado no OverlayFilterRender; linhas-guia e avisos ficam só na tela do celular.
 */
public class LiveStudio {
  static final int REQ_IMG = 3, REQ_VID = 4, REQ_FONT = 5;
  static final String[] POS_NAMES = {"↖", "↑", "↗", "←", "•", "→", "↙", "↓", "↘"};
  static final int[] TEXT_COLORS = {Color.WHITE, 0xFF111111, 0xFFFFC21A, 0xFFFF2D2D, 0xFF2F8CFF, 0xFF3DDC84};
  static final int[] BOX_COLORS = {0x00000000, 0xC0000000, 0xE6FF2D2D, 0xE62F8CFF, 0xE6FFFFFF, 0xE6FFB020};
  static final String[] BOX_NAMES = {"Sem fundo", "Preto", "Vermelho", "Azul", "Branco", "Laranja"};
  static final int[] BG_COLORS = {0xFF0B0F17, 0xFF000000, 0xFF14213D, 0xFF3A0D12, 0xFF0F2E1F, 0xFF2B1A47};

  /** Fontes do próprio Android: {nome na tela, família}. */
  static final String[][] FONTS = {
      {"Padrão", "sans-serif"}, {"Grossa", "sans-serif-black"}, {"Média", "sans-serif-medium"}, {"Fina", "sans-serif-light"},
      {"Condensada", "sans-serif-condensed"}, {"Serifada", "serif"}, {"Máquina", "monospace"}, {"Manuscrita", "cursive"},
      {"Casual", "casual"}, {"Versalete", "sans-serif-smallcaps"}};
  static final String[] STYLE_NAMES = {"Normal", "Negrito", "Itálico", "Negrito itálico"};
  static final int[] STYLES = {Typeface.NORMAL, Typeface.BOLD, Typeface.ITALIC, Typeface.BOLD_ITALIC};

  /** Animações (mesmos números do OverlayFilterRender). */
  static final String[] ANIM_NAMES = {"Parado", "Letreiro ←", "Letreiro →", "Subindo (créditos)", "Entrar deslizando",
      "Surgir", "Pulsar", "Subir e ficar", "Zoom de entrada"};

  static final String SRC_PHONE = "phone", SRC_USB = "usb", SRC_NONE = "none";

  final MainActivity a;
  OverlayFilterRender filter;
  JSONObject data;
  int editing = -1;               // camada sendo editada (imagem/vídeo/fonte escolhidos voltam para ela)
  String pickTarget = "layer";    // "layer", "bg" ou "swap"
  final HashMap<String, Bitmap> cache = new HashMap<>();
  final HashMap<String, Typeface> fonts = new HashMap<>();
  LinearLayout bar;               // barra de cenas na tela da câmera
  LinearLayout section;           // seção no painel "Ao vivo"
  ImageView previewView;
  AlertDialog dlg;
  long animStart = SystemClock.uptimeMillis();

  // edição com o dedo na prévia: arrastar move, pinça aumenta/diminui; ímã e linhas-guia
  final ArrayList<RectF> rects = new ArrayList<>();
  int sel = -1;                   // camada selecionada (-2 = capa)
  float downX, downY, startFx, startFy, startDist, startSize, startRw, startRh;
  long lastApply = 0;
  boolean dragging = false;
  boolean gCX, gCY, gL, gR, gT, gB;   // linhas em que o elemento "grudou"

  // vídeo da cena
  MediaPlayer player;
  String playerUri = null;
  boolean playerReady = false;
  Surface playerSurface = null;

  // webcam USB
  String phoneCamId = null;

  // som: microfone da cena e som do vídeo direto na live
  VideoAudio vaudio;
  volatile boolean micOn = true, vidToLive = false, vidLoop = true;
  short[] mixBuf = new short[0];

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

  static JSONObject scene(String name, String src, int bg, JSONArray layers) throws Exception {
    return new JSONObject().put("name", name).put("src", src).put("cam", !SRC_NONE.equals(src)).put("bg", bg).put("bgImg", "").put("layers", layers);
  }

  static JSONObject defaults() {
    try {
      JSONArray sc = new JSONArray();
      sc.put(scene("Câmera", SRC_PHONE, 0xFF0B0F17, new JSONArray()));
      sc.put(scene("Câmera + título", SRC_PHONE, 0xFF0B0F17, new JSONArray()
          .put(text("Seja bem-vindo à nossa live", 9, 4.2f, Color.WHITE, 0xC0000000))
          .put(text("AO VIVO", 2, 3.2f, Color.WHITE, 0xE6FF2D2D))));
      sc.put(scene("Capa: já vai começar", SRC_NONE, 0xFF0B0F17, new JSONArray()
          .put(text("A live já vai começar", 4, 6.5f, Color.WHITE, 0))
          .put(text("Fique com a gente", 7, 3.6f, 0xFFFFC21A, 0))));
      sc.put(scene("Intervalo", SRC_NONE, 0xFF14213D, new JSONArray()
          .put(text("Voltamos já", 4, 7f, Color.WHITE, 0))));
      sc.put(scene("Encerramento", SRC_NONE, 0xFF000000, new JSONArray()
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

  /** De onde vem a imagem da cena: câmera do celular, webcam USB ou nenhuma (capa). */
  static String src(JSONObject s) {
    String v = s.optString("src", "");
    if (v.isEmpty()) v = s.optBoolean("cam", true) ? SRC_PHONE : SRC_NONE;
    return v;
  }
  static boolean hasCam(JSONObject s) { return !SRC_NONE.equals(src(s)); }

  void setSrc(JSONObject s, String v) {
    try { s.put("src", v); s.put("cam", !SRC_NONE.equals(v)); } catch (Throwable ignored) { }
  }

  boolean guidesOn() { return data().optBoolean("guides", true); }
  boolean snapOn() { return data().optBoolean("snap", true); }

  static boolean isText(JSONObject l) { String t = l.optString("t", "text"); return !"img".equals(t) && !"vid".equals(t); }
  static boolean isImg(JSONObject l) { return "img".equals(l.optString("t")); }
  static boolean isVid(JSONObject l) { return "vid".equals(l.optString("t")); }

  // ------------------------------------------------------------------ desenho
  void attach(OverlayFilterRender f) {
    filter = f;
    playerSurface = null;
    apply();
    bindPlayerSurface(0);
    a.ui.postDelayed(this::syncCamera, 1500);
  }

  int[] frameSize() {
    int w = filter != null ? filter.getFrameWidth() : 0, h = filter != null ? filter.getFrameHeight() : 0;
    if (w <= 0 || h <= 0) { w = a.vert() ? 1080 : 1920; h = a.vert() ? 1920 : 1080; }
    float k = 1280f / Math.max(w, h);
    if (k < 1f) { w = Math.round(w * k); h = Math.round(h * k); }
    return new int[]{w & ~1, h & ~1};
  }

  /** Manda a cena ativa para o vídeo (live e gravação) e atualiza a prévia. */
  void apply() {
    try {
      JSONObject s = scene();
      boolean cam = hasCam(s);
      micOn = s.optBoolean("mic", true);
      int[] fs = frameSize();
      int W = fs[0], H = fs[1];
      HashSet<Integer> animated = new HashSet<>();
      OverlayFilterRender.Sprite[] sp = buildSprites(s, W, H, animated);
      Bitmap bgB = cam ? null : composeBg(s, W, H);
      Bitmap front = composeFront(s, W, H, animated);
      if (filter != null) filter.setScene(cam, bgB, front, sp);
      syncVideo(s, W, H);
      if (previewView != null) previewView.setImageBitmap(composePreview(s, W, H));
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

  /** Fundo da cena sem câmera: cor + capa (centralizada; preenchendo ou inteira). */
  Bitmap composeBg(JSONObject s, int W, int H) {
    Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
    drawBg(new Canvas(out), s, W, H);
    return out;
  }

  void drawBg(Canvas c, JSONObject s, int W, int H) {
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    c.drawColor(s.optInt("bg", 0xFF0B0F17));
    Bitmap bg = image(s.optString("bgImg", ""), Math.max(W, H));
    if (bg == null) return;
    boolean fit = "fit".equals(s.optString("bgFit", "fill"));
    float kw = (float) W / bg.getWidth(), kh = (float) H / bg.getHeight();
    float k = (fit ? Math.min(kw, kh) : Math.max(kw, kh)) * (float) s.optDouble("bgZ", 1);
    float dw = bg.getWidth() * k, dh = bg.getHeight() * k;
    float cx = W / 2f + (float) s.optDouble("bgX", 0) * W, cy = H / 2f + (float) s.optDouble("bgY", 0) * H;
    c.drawBitmap(bg, null, new RectF(cx - dw / 2f, cy - dh / 2f, cx + dw / 2f, cy + dh / 2f), p);
  }

  /** Textos e imagens fixos (os animados vão separados). null quando não há nada. */
  Bitmap composeFront(JSONObject s, int W, int H, HashSet<Integer> animated) {
    JSONArray ls = s.optJSONArray("layers");
    if (ls == null) return null;
    boolean any = false;
    for (int i = 0; i < ls.length(); i++) {
      JSONObject l = ls.optJSONObject(i);
      if (l != null && l.optBoolean("on", true) && !isVid(l)) { any = true; break; }
    }
    if (!any) return null;
    Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(out);
    drawLayers(c, s, W, H, animated, null);
    return out;
  }

  /** Prévia do painel: tudo junto + linhas-guia (as linhas nunca vão para a live). */
  Bitmap composePreview(JSONObject s, int W, int H) {
    Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(out);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    String src = src(s);
    if (SRC_NONE.equals(src)) drawBg(c, s, W, H);
    else {
      p.setShader(new LinearGradient(0, 0, W, H, 0xFF2A3446, 0xFF121722, Shader.TileMode.CLAMP));
      c.drawRect(0, 0, W, H, p); p.setShader(null);
      p.setColor(0x66FFFFFF); p.setTextSize(Math.min(W, H) * 0.07f); p.setTextAlign(Paint.Align.CENTER); p.setTypeface(Typeface.DEFAULT_BOLD);
      c.drawText(SRC_USB.equals(src) ? "WEBCAM USB" : "CÂMERA", W / 2f, H / 2f, p); p.setTextAlign(Paint.Align.LEFT);
    }
    rects.clear();
    drawLayers(c, s, W, H, null, rects);
    // contorno da camada selecionada
    if (sel >= 0 && sel < rects.size() && rects.get(sel) != null) {
      Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG); sp.setStyle(Paint.Style.STROKE); sp.setStrokeWidth(Math.max(2f, W / 300f));
      sp.setColor(Views.BLUE); sp.setPathEffect(new DashPathEffect(new float[]{W / 60f, W / 90f}, 0));
      c.drawRect(rects.get(sel), sp);
    }
    drawGuides(c, W, H);
    return out;
  }

  /**
   * Desenha as camadas. Vídeo sempre fica atrás dos textos/imagens.
   * outRects != null → modo prévia (desenha a miniatura do vídeo e guarda os retângulos para o toque).
   */
  void drawLayers(Canvas c, JSONObject s, int W, int H, HashSet<Integer> skip, ArrayList<RectF> outRects) {
    JSONArray ls = s.optJSONArray("layers");
    if (ls == null) return;
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    float m = Math.min(W, H) * 0.045f;
    RectF[] rs = new RectF[ls.length()];
    boolean preview = outRects != null;
    // 1) vídeos (só a miniatura na prévia; na live o vídeo de verdade entra por baixo)
    if (preview) {
      for (int i = 0; i < ls.length(); i++) {
        JSONObject l = ls.optJSONObject(i);
        if (l == null || !isVid(l) || !l.optBoolean("on", true)) continue;
        float[] r = videoRect(l, W, H);
        RectF vr = new RectF(r[0] * W, r[1] * H, r[2] * W, r[3] * H);
        c.save(); c.clipRect(0, 0, W, H);
        Bitmap th = image(l.optString("thumb"), Math.max(W, H));
        if (th != null) c.drawBitmap(th, null, vr, p);
        else { p.setColor(0xFF000000); c.drawRect(vr, p); }
        c.restore();
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG); tp.setColor(0xCCFFFFFF); tp.setTextSize(Math.min(W, H) * 0.045f); tp.setTypeface(Typeface.DEFAULT_BOLD);
        tp.setShadowLayer(6, 0, 2, 0xAA000000);
        RectF vis = new RectF(Math.max(0, vr.left), Math.max(0, vr.top), Math.min(W, vr.right), Math.min(H, vr.bottom));
        c.drawText("▶ VÍDEO", vis.left + m * 0.6f, vis.top + m * 0.6f + tp.getTextSize(), tp);
        if (!"full".equals(l.optString("fit", "full")) && !"fitall".equals(l.optString("fit"))) rs[i] = vr;   // janela: dá para arrastar
      }
    }
    // 2) textos e imagens
    for (int i = 0; i < ls.length(); i++) {
      JSONObject l = ls.optJSONObject(i);
      if (l == null || !l.optBoolean("on", true) || isVid(l)) continue;
      boolean anim = skip != null && skip.contains(i);
      if (isImg(l)) {
        if (anim) continue;
        Bitmap b = image(l.optString("path"), Math.max(W, H));
        if (b == null) continue;
        RectF r = imageRect(l, b, W, H, m);
        p.setAlpha(Math.round(255 * l.optInt("alpha", 100) / 100f));
        c.drawBitmap(b, null, r, p);
        p.setAlpha(255);
        rs[i] = r;
      } else {
        TL t = layoutText(l, W, H, m, false);
        if (t == null) continue;
        float[] xy = textOrigin(l, t, W, H, m);
        int an = l.optInt("anim", 0);
        if (anim) {
          // letreiro com fundo: a faixa fica parada de ponta a ponta e só o texto corre
          if ((an == OverlayFilterRender.ANIM_MARQUEE_LEFT || an == OverlayFilterRender.ANIM_MARQUEE_RIGHT) && (t.box != 0 || t.band)) {
            Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG); bp.setColor(t.box == 0 ? 0xC0000000 : t.box);
            c.drawRect(0, xy[1], W, xy[1] + t.eh, bp);
          }
          continue;
        }
        rs[i] = drawTextAt(c, t, xy[0], xy[1], true);
      }
    }
    if (outRects != null) for (RectF r : rs) outRects.add(r);
  }

  RectF imageRect(JSONObject l, Bitmap b, int W, int H, float m) {
    float ew = W * (float) l.optDouble("scale", 25) / 100f, eh = ew * b.getHeight() / b.getWidth();
    if (eh > H) { eh = H; ew = eh * b.getWidth() / b.getHeight(); }
    float[] xy = l.has("fx") ? new float[]{(float) l.optDouble("fx") * W - ew / 2f, (float) l.optDouble("fy") * H - eh / 2f} : place(l.optInt("pos", 4), ew, eh, W, H, m);
    return new RectF(xy[0], xy[1], xy[0] + ew, xy[1] + eh);
  }

  static float[] place(int pos, float ew, float eh, int W, int H, float m) {
    int col = pos % 3, row = Math.min(2, pos / 3);
    float x = col == 0 ? m : col == 1 ? (W - ew) / 2f : W - ew - m;
    float y = row == 0 ? m : row == 1 ? (H - eh) / 2f : H - eh - m;
    return new float[]{x, y};
  }

  // ------------------------------------------------------------------ textos
  Typeface typeface(JSONObject l) {
    String f = l.optString("font", "sans-serif");
    int st = l.optInt("fst", Typeface.BOLD);
    String key = f + "|" + st;
    Typeface t = fonts.get(key);
    if (t != null) return t;
    try {
      if (f.startsWith("/")) t = Typeface.create(Typeface.createFromFile(f), st);
      else t = Typeface.create(f, st);
    } catch (Throwable e) { t = Typeface.create("sans-serif", st); }
    fonts.put(key, t);
    return t;
  }

  /** Medidas de um texto já com fonte, tamanho e fundo. */
  static class TL {
    String[] lines; Paint p; Paint.FontMetrics fm;
    float size, lw, lh, pad, ew, eh; int box, col; boolean band;
  }

  TL layoutText(JSONObject l, int W, int H, float m, boolean sprite) {
    String txt = l.optString("txt", "");
    if (txt.trim().isEmpty()) return null;
    TL t = new TL();
    int pos = l.optInt("pos", 4);
    t.size = H * (float) l.optDouble("size", 5) / 100f;
    if (W < H) t.size = W * (float) l.optDouble("size", 5) / 56f;   // vertical: proporcional à largura
    t.p = new Paint(Paint.ANTI_ALIAS_FLAG);
    t.p.setTextSize(t.size); t.p.setTypeface(typeface(l)); t.p.setColor(l.optInt("color", Color.WHITE));
    t.lines = txt.split("\n");
    for (String s : t.lines) t.lw = Math.max(t.lw, t.p.measureText(s));
    t.fm = t.p.getFontMetrics();
    t.lh = t.fm.descent - t.fm.ascent; t.pad = t.size * 0.45f;
    t.box = l.optInt("box", 0);
    t.band = pos == 9;
    t.col = t.band ? 0 : pos % 3;
    if (t.band) {
      t.eh = t.lh * t.lines.length + t.pad * 2;
      t.ew = t.lw + t.pad * 3.2f;
      if (!sprite) t.ew = Math.min(W - 2 * m, t.ew);
    } else {
      t.ew = t.lw + (t.box != 0 ? t.pad * 2 : 0);
      t.eh = t.lh * t.lines.length + (t.box != 0 ? t.pad * 1.4f : 0);
    }
    return t;
  }

  float[] textOrigin(JSONObject l, TL t, int W, int H, float m) {
    if (l.has("fx")) return new float[]{(float) l.optDouble("fx") * W - t.ew / 2f, (float) l.optDouble("fy") * H - t.eh / 2f};
    if (t.band) return new float[]{m, H - t.eh - m * 2.2f};
    return place(l.optInt("pos", 4), t.ew, t.eh, W, H, m);
  }

  /** Desenha o texto com o canto de cima-esquerda em (x, y). withBox=false desenha só as letras. */
  RectF drawTextAt(Canvas c, TL t, float x, float y, boolean withBox) {
    Paint p = t.p;
    if (t.band) {
      if (withBox) {
        Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
        bp.setColor(t.box == 0 ? 0xC0000000 : t.box);
        c.drawRoundRect(new RectF(x, y, x + t.ew, y + t.eh), t.size * 0.25f, t.size * 0.25f, bp);
        bp.setColor(Views.ACC);
        c.drawRect(x, y, x + t.size * 0.22f, y + t.eh, bp);
      } else p.setShadowLayer(t.size * 0.12f, 0, t.size * 0.05f, 0xAA000000);
      float yy = y + t.pad - t.fm.ascent;
      for (String s : t.lines) { c.drawText(s, x + t.pad * 1.6f, yy, p); yy += t.lh; }
      p.clearShadowLayer();
      return new RectF(x, y, x + t.ew, y + t.eh);
    }
    boolean box = t.box != 0;
    if (box && withBox) {
      Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG); bp.setColor(t.box);
      c.drawRoundRect(new RectF(x, y, x + t.ew, y + t.eh), t.size * 0.3f, t.size * 0.3f, bp);
    } else {
      p.setShadowLayer(t.size * 0.12f, 0, t.size * 0.05f, 0xAA000000);
    }
    float yy = y + (box ? t.pad * 0.7f : 0) - t.fm.ascent;
    for (String s : t.lines) {
      float sw = p.measureText(s);
      float xx = t.col == 0 ? x + (box ? t.pad : 0) : t.col == 1 ? x + (t.ew - sw) / 2f : x + t.ew - sw - (box ? t.pad : 0);
      c.drawText(s, xx, yy, p); yy += t.lh;
    }
    p.clearShadowLayer();
    return new RectF(x, y, x + t.ew, y + t.eh);
  }

  // ------------------------------------------------------------------ animados
  OverlayFilterRender.Sprite[] buildSprites(JSONObject s, int W, int H, HashSet<Integer> used) {
    ArrayList<OverlayFilterRender.Sprite> out = new ArrayList<>();
    JSONArray ls = s.optJSONArray("layers");
    if (ls == null) return new OverlayFilterRender.Sprite[0];
    float m = Math.min(W, H) * 0.045f;
    for (int i = 0; i < ls.length() && out.size() < OverlayFilterRender.MAX_SPRITES; i++) {
      JSONObject l = ls.optJSONObject(i);
      if (l == null || !l.optBoolean("on", true) || isVid(l)) continue;
      int an = l.optInt("anim", 0);
      if (an <= 0) continue;
      OverlayFilterRender.Sprite sp = new OverlayFilterRender.Sprite();
      sp.anim = an; sp.speed = (float) l.optDouble("spd", 1); sp.start = animStart;
      try {
        if (isImg(l)) {
          Bitmap b = image(l.optString("path"), Math.max(W, H));
          if (b == null) continue;
          RectF r = imageRect(l, b, W, H, m);
          int bw = Math.max(2, Math.round(r.width())), bh = Math.max(2, Math.round(r.height()));
          Bitmap bm = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
          Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
          p.setAlpha(Math.round(255 * l.optInt("alpha", 100) / 100f));
          new Canvas(bm).drawBitmap(b, null, new Rect(0, 0, bw, bh), p);
          sp.bmp = bm; sp.x = r.left / W; sp.y = r.top / H; sp.w = r.width() / W; sp.h = r.height() / H;
        } else {
          boolean marquee = an == OverlayFilterRender.ANIM_MARQUEE_LEFT || an == OverlayFilterRender.ANIM_MARQUEE_RIGHT;
          TL t = layoutText(l, W, H, m, marquee);
          if (t == null) continue;
          float[] xy = textOrigin(l, t, W, H, m);
          float ew = t.ew, eh = t.eh;
          float k = Math.min(1f, 4096f / Math.max(ew, eh));   // limite de tamanho da textura
          int bw = Math.max(2, (int) Math.ceil(ew * k)), bh = Math.max(2, (int) Math.ceil(eh * k));
          Bitmap bm = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
          Canvas c = new Canvas(bm); c.scale(k, k);
          drawTextAt(c, t, 0, 0, !(marquee && (t.box != 0 || t.band)));
          sp.bmp = bm; sp.x = xy[0] / W; sp.y = xy[1] / H; sp.w = ew / W; sp.h = eh / H;
        }
      } catch (Throwable e) { continue; }
      out.add(sp);
      used.add(i);
    }
    return out.toArray(new OverlayFilterRender.Sprite[0]);
  }

  void restartAnimations() { animStart = SystemClock.uptimeMillis(); apply(); }

  // ------------------------------------------------------------------ vídeo
  /** Retângulo do vídeo (0..1): esquerda, topo, direita, baixo. */
  float[] videoRect(JSONObject l, int W, int H) {
    float vw = (float) l.optDouble("vw", 16), vh = (float) l.optDouble("vh", 9);
    if (player != null && playerReady && l.optString("uri").equals(playerUri) && !l.has("vw")) {
      try { if (player.getVideoWidth() > 0) { vw = player.getVideoWidth(); vh = player.getVideoHeight(); } } catch (Throwable ignored) { }
    }
    String fit = l.optString("fit", "full");
    float dw, dh, cx = 0.5f, cy = 0.5f;
    if ("win".equals(fit)) {
      float ew = W * (float) l.optDouble("scale", 45) / 100f, eh = ew * vh / vw;
      if (eh > H) { eh = H; ew = eh * vw / vh; }
      dw = ew / W; dh = eh / H;
      cx = (float) l.optDouble("fx", 0.5); cy = (float) l.optDouble("fy", 0.5);
    } else {
      float k = "fitall".equals(fit) ? Math.min(W / vw, H / vh) : Math.max(W / vw, H / vh);
      dw = vw * k / W; dh = vh * k / H;
    }
    return new float[]{cx - dw / 2f, cy - dh / 2f, cx + dw / 2f, cy + dh / 2f};
  }

  JSONObject activeVideo(JSONObject s) {
    JSONArray ls = s.optJSONArray("layers");
    if (ls == null) return null;
    for (int i = 0; i < ls.length(); i++) {
      JSONObject l = ls.optJSONObject(i);
      if (l != null && isVid(l) && l.optBoolean("on", true) && !l.optString("uri").isEmpty()) return l;
    }
    return null;
  }

  void syncVideo(JSONObject s, int W, int H) {
    JSONObject v = activeVideo(s);
    if (v == null) { stopVideo(); if (filter != null) filter.setVideo(false, 0, 0, 1, 1); return; }
    String uri = v.optString("uri");
    if (!uri.equals(playerUri)) startVideo(uri);
    String snd = soundMode(v);
    vidLoop = v.optBoolean("loop", true);
    float vv = v.optInt("vol", 80) / 100f;
    if (player != null) {
      try {
        player.setLooping(false);   // a repetição é feita à mão para o som da live recomeçar junto
        // na live o som vai direto pelo app; com o microfone da cena desligado ele também toca no alto-falante (para você ouvir, sem eco)
        float vol = "speaker".equals(snd) || ("live".equals(snd) && !micOn) ? vv : 0f;
        player.setVolume(vol, vol);
      } catch (Throwable ignored) { }
    }
    vidToLive = "live".equals(snd);
    VideoAudio va = vaudio;
    if (va != null) va.volume = vv;
    if (!vidToLive && va != null) { va.stop(); vaudio = null; }
    else if (vidToLive && va == null && playerReady) startVideoAudio(vv);
    float[] r = videoRect(v, W, H);
    if (filter != null) filter.setVideo(playerReady, r[0], r[1], r[2], r[3]);
  }

  void startVideo(String uri) {
    stopVideo();
    playerUri = uri;
    try {
      MediaPlayer mp = new MediaPlayer();
      player = mp;
      mp.setDataSource(a, Uri.parse(uri));
      mp.setOnPreparedListener(x -> {
        if (player != x) return;
        playerReady = true;
        try { x.start(); } catch (Throwable ignored) { }
        apply();
      });
      mp.setOnErrorListener((x, w, e) -> {
        if (player == x) { a.toast("Não consegui tocar esse vídeo (formato não aceito pelo celular)."); stopVideo(); if (filter != null) filter.setVideo(false, 0, 0, 1, 1); }
        return true;
      });
      mp.setOnCompletionListener(x -> {
        if (player != x || !vidLoop) return;   // sem repetir: fica no último quadro
        try { x.seekTo(0); x.start(); } catch (Throwable ignored) { }
        if (vidToLive) startVideoAudio(vaudio != null ? vaudio.volume : 1f);
      });
      bindPlayerSurface(0);
      mp.prepareAsync();
    } catch (Throwable e) {
      a.toast("Não consegui abrir o vídeo: " + e.getMessage());
      stopVideo();
    }
  }

  /** Liga o tocador à superfície do filtro (ela só existe depois que a câmera começou a desenhar). */
  void bindPlayerSurface(int tries) {
    if (player == null || filter == null) return;
    Surface s = filter.getVideoSurface();
    if (s == null) { if (tries < 40) a.ui.postDelayed(() -> bindPlayerSurface(tries + 1), 250); return; }
    if (s == playerSurface) return;
    try { player.setSurface(s); playerSurface = s; } catch (Throwable ignored) { }
  }

  /** Som do vídeo: "live" (direto na transmissão), "speaker" (alto-falante) ou "off". */
  static String soundMode(JSONObject l) {
    String s = l.optString("snd", "");
    if (s.isEmpty()) s = "live";   // vídeos colocados antes da versão 2.2 também vão com som para a live
    return s;
  }

  /** (Re)começa o som do vídeo para a live, junto com a imagem. */
  void startVideoAudio(float vol) {
    VideoAudio old = vaudio;
    vaudio = null;
    if (old != null) old.stop();
    if (playerUri == null || !vidToLive) return;
    try {
      VideoAudio va = new VideoAudio(a, Uri.parse(playerUri), a.pi("sr", 48000), a.pb("stereo", true) ? 2 : 1);
      va.volume = vol;
      va.start();
      vaudio = va;
    } catch (Throwable ignored) { }
  }

  /** Chamado pelo áudio da live/gravação: desliga o microfone da cena e/ou mistura o som do vídeo. */
  byte[] mixAudio(byte[] pcm) {
    boolean mic = micOn;
    VideoAudio va = vidToLive ? vaudio : null;
    if (mic && va == null) return pcm;
    int n = pcm.length / 2;
    if (mixBuf.length < n) mixBuf = new short[n];
    if (va != null) va.read(mixBuf, n);
    for (int i = 0; i < n; i++) {
      int m = mic ? (short) ((pcm[2 * i] & 0xFF) | (pcm[2 * i + 1] << 8)) : 0;
      int v = va != null ? mixBuf[i] : 0;
      int s = Math.max(-32768, Math.min(32767, m + v));
      pcm[2 * i] = (byte) s; pcm[2 * i + 1] = (byte) (s >> 8);
    }
    return pcm;
  }

  void stopVideo() {
    VideoAudio va = vaudio;
    vaudio = null; vidToLive = false;
    if (va != null) va.stop();
    MediaPlayer mp = player;
    player = null; playerUri = null; playerReady = false; playerSurface = null;
    if (mp != null) { try { mp.stop(); } catch (Throwable ignored) { } try { mp.release(); } catch (Throwable ignored) { } }
  }

  // ------------------------------------------------------------------ webcam USB
  /** Webcam ligada no USB (o Android mostra como câmera "externa"). */
  String findUsbCam() {
    try {
      CameraManager m = (CameraManager) a.getSystemService(android.content.Context.CAMERA_SERVICE);
      for (String id : m.getCameraIdList()) {
        Integer f = m.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
        if (f != null && f == CameraCharacteristics.LENS_FACING_EXTERNAL) return id;
      }
    } catch (Throwable ignored) { }
    return null;
  }

  boolean isExternal(String id) {
    try {
      CameraManager m = (CameraManager) a.getSystemService(android.content.Context.CAMERA_SERVICE);
      Integer f = m.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
      return f != null && f == CameraCharacteristics.LENS_FACING_EXTERNAL;
    } catch (Throwable e) { return false; }
  }

  /** Troca para a webcam quando a cena pede, e volta para a câmera do celular quando sai dela. */
  void syncCamera() {
    if (a.cam == null || a.stream == null) return;
    try { if (!a.stream.isOnPreview()) return; } catch (Throwable e) { return; }
    String cur;
    try { cur = String.valueOf(a.cam.getCurrentCameraId()); } catch (Throwable e) { return; }
    String src = src(scene());
    if (SRC_USB.equals(src)) {
      String ext = findUsbCam();
      if (ext == null) { a.toast("Nenhuma webcam USB encontrada. Conecte com um adaptador USB-C (OTG) e toque em \"Procurar webcam\"."); return; }
      if (!ext.equals(cur)) { if (!isExternal(cur)) phoneCamId = cur; openCam(ext, true); }
    } else if (isExternal(cur)) {
      openCam(phoneCamId != null ? phoneCamId : "0", false);
    }
  }

  void openCam(String id, boolean usb) {
    final long t0 = SystemClock.uptimeMillis();
    try { a.cam.openCameraId(id); } catch (Throwable e) { a.toast(usb ? "A webcam não abriu." : "Não consegui voltar para a câmera do celular."); return; }
    a.shutterNs = null; a.iso = null; a.autoIso = 0; a.focus = null; a.zoom = 1f; a.torch = false;
    try { a.iTorch.setActive(false); } catch (Throwable ignored) { }
    a.ui.postDelayed(a::afterCameraOpen, 900);
    if (usb) a.ui.postDelayed(() -> {
      if (a.lastResultMs < t0) {
        a.toast("A webcam não aceitou esta resolução/fps. Tente 1080p ou 720p a 30 fps nas configurações.");
        try { a.cam.openCameraId(phoneCamId != null ? phoneCamId : "0"); } catch (Throwable ignored) { }
        a.ui.postDelayed(a::afterCameraOpen, 900);
      }
    }, 3000);
  }

  // ------------------------------------------------------------------ troca de cena
  void setActive(int i) {
    sel = -1;
    try { data().put("active", i); } catch (Throwable ignored) { }
    animStart = SystemClock.uptimeMillis();
    save(); apply();
    syncCamera();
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
      TextView t = a.chip((sc.optJSONObject(i).optBoolean("mic", true) ? "" : "🔇 ") + sc.optJSONObject(i).optString("name"), i == active());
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
    TextView sub = a.text("Como no OBS: monte cenas com vídeos, textos, imagens e capa. Toque numa cena para colocá-la no ar.", 11, MainActivity.DIM);
    sub.setPadding(a.dp(2), 0, 0, a.dp(8)); p.addView(sub);

    // pré-visualização da cena
    int[] fs = frameSize();
    previewView = new ImageView(a);
    previewView.setScaleType(ImageView.ScaleType.FIT_CENTER);
    previewView.setBackground(a.round(0xFF000000, 10));
    previewView.setImageBitmap(composePreview(scene(), fs[0], fs[1]));
    int sw = a.getResources().getDisplayMetrics().widthPixels - a.dp(32);
    int ph = fs[1] > fs[0] ? Math.round(sw * 0.55f * fs[1] / fs[0]) : Math.round(sw * (float) fs[1] / fs[0]);
    p.addView(previewView, new LinearLayout.LayoutParams(-1, ph));
    previewView.setOnTouchListener(this::onPreviewTouch);
    TextView how = a.text("Na prévia: toque num texto/imagem e arraste · dois dedos aumentam/diminuem · as linhas-guia ficam amarelas quando o item encaixa no centro ou na margem" + (hasCam(scene()) ? "" : " · sem nada selecionado, arraste/pinça ajusta a capa") + ". As linhas não aparecem na live.", 10, MainActivity.DIM);
    how.setPadding(a.dp(2), a.dp(4), 0, 0); p.addView(how);

    LinearLayout gr = new LinearLayout(a); gr.setPadding(0, a.dp(8), 0, 0);
    gr.addView(toggleChip("Linhas-guia", guidesOn(), on -> { try { data().put("guides", on); } catch (Throwable ignored) { } save(); refreshPreview(); }));
    gr.addView(toggleChip("Ímã (encaixar)", snapOn(), on -> { try { data().put("snap", on); } catch (Throwable ignored) { } save(); }), lpLeft());
    TextView ra = a.chip("▶ Repetir animações", false);
    ra.setOnClickListener(v -> restartAnimations());
    gr.addView(ra, lpLeft());
    gr.addView(toggleChip("Avisos foco/ruído (só p/ mim)", a.pb("qwarn", true), on -> { a.put("qwarn", on); a.quality.refresh(); }), lpLeft());
    HorizontalScrollView ghs = new HorizontalScrollView(a); ghs.setHorizontalScrollBarEnabled(false); ghs.addView(gr); p.addView(ghs);

    // cenas
    LinearLayout row = new LinearLayout(a); row.setPadding(0, a.dp(10), 0, a.dp(4));
    JSONArray sc = scenes();
    for (int i = 0; i < sc.length(); i++) {
      final int ix = i;
      boolean on = i == active();
      JSONObject si = sc.optJSONObject(i);
      LinearLayout card = a.vbox(); card.setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(8));
      card.setBackground(a.round(on ? 0xFF3A1216 : MainActivity.CARD, 10));
      String kind = SRC_USB.equals(src(si)) ? "webcam" : hasCam(si) ? "câmera" : "capa";
      TextView tag = a.text(on ? "● NO AR" : kind, 10, on ? MainActivity.REC : MainActivity.DIM);
      tag.setTypeface(Typeface.DEFAULT_BOLD);
      card.addView(tag);
      TextView n = a.text(si.optString("name"), 14, MainActivity.INK); n.setTypeface(Typeface.DEFAULT_BOLD);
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
    TextView ft = a.text("Itens da cena \"" + s.optString("name") + "\"", 14, MainActivity.INK);
    ft.setTypeface(Typeface.DEFAULT_BOLD); ft.setPadding(a.dp(2), a.dp(14), 0, a.dp(6)); p.addView(ft);

    LinearLayout box = a.vbox(); box.setBackground(a.round(MainActivity.CARD, 12)); box.setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(10));
    p.addView(box, new LinearLayout.LayoutParams(-1, -2));

    // de onde vem a imagem
    TextView il = a.text("Imagem principal da cena", 12, MainActivity.DIM); il.setPadding(0, 0, 0, a.dp(4)); box.addView(il);
    String cur = src(s);
    String[] srcNames = {"📱 Câmera do celular", "🔌 Webcam USB", "🖼 Só capa"};
    String[] srcVals = {SRC_PHONE, SRC_USB, SRC_NONE};
    LinearLayout sr = new LinearLayout(a);
    for (int i = 0; i < 3; i++) {
      final String v = srcVals[i];
      TextView c = a.chip(srcNames[i], v.equals(cur));
      c.setOnClickListener(x -> { setSrc(s, v); save(); apply(); syncCamera(); build(section); });
      sr.addView(c, i == 0 ? new LinearLayout.LayoutParams(-2, -2) : lpLeft());
    }
    HorizontalScrollView shs = new HorizontalScrollView(a); shs.setHorizontalScrollBarEnabled(false); shs.addView(sr); box.addView(shs);

    // microfone do celular nesta cena
    boolean micScene = s.optBoolean("mic", true);
    TextView mc = a.chip(micScene ? "🎙 Microfone do celular: LIGADO" : "🔇 Microfone do celular: DESLIGADO", micScene);
    if (!micScene) mc.setBackground(a.round(0xFF5A1A1F, 8));
    mc.setOnClickListener(x -> { put(s, "mic", !s.optBoolean("mic", true)); save(); apply(); build(section); });
    LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2); mlp.topMargin = a.dp(8);
    box.addView(mc, mlp);
    TextView mh = a.text("Vale para a live e a gravação enquanto esta cena estiver no ar.", 10, MainActivity.DIM);
    mh.setPadding(0, a.dp(2), 0, 0); box.addView(mh);

    if (SRC_USB.equals(cur)) {
      String ext = findUsbCam();
      TextView st = a.text(ext != null ? "✓ Webcam USB conectada. Ela aparece na live quando esta cena estiver no ar."
          : "Nenhuma webcam encontrada. Ligue a webcam no celular com um adaptador USB-C (OTG) e toque em Procurar. O Android do celular precisa aceitar webcam USB.", 11, ext != null ? MainActivity.OK : MainActivity.ACC);
      st.setPadding(0, a.dp(6), 0, a.dp(4)); box.addView(st);
      TextView look = a.chip("Procurar webcam", false);
      look.setOnClickListener(v -> { build(section); if (active() >= 0) syncCamera(); });
      box.addView(look, new LinearLayout.LayoutParams(-2, -2));
    }

    if (SRC_NONE.equals(cur)) {
      TextView bl = a.text("Capa / fundo", 12, MainActivity.DIM); bl.setPadding(0, a.dp(10), 0, a.dp(4)); box.addView(bl);
      LinearLayout bgr = new LinearLayout(a); bgr.setGravity(Gravity.CENTER_VERTICAL);
      boolean hasImg = !s.optString("bgImg", "").isEmpty();
      TextView img = a.chip(hasImg ? "Trocar capa" : "Escolher imagem de capa", false);
      img.setOnClickListener(v -> pickImage("bg"));
      bgr.addView(img);
      if (hasImg) {
        TextView ce = a.chip("⊕ Centralizar", false);
        ce.setOnClickListener(v -> { centerCover(s); save(); apply(); });
        bgr.addView(ce, lpLeft());
        boolean fit = "fit".equals(s.optString("bgFit", "fill"));
        TextView fl = a.chip("Preencher", !fit);
        fl.setOnClickListener(v -> { try { s.put("bgFit", "fill"); } catch (Throwable ignored) { } centerCover(s); save(); apply(); build(section); });
        bgr.addView(fl, lpLeft());
        TextView fa = a.chip("Inteira", fit);
        fa.setOnClickListener(v -> { try { s.put("bgFit", "fit"); } catch (Throwable ignored) { } centerCover(s); save(); apply(); build(section); });
        bgr.addView(fa, lpLeft());
        TextView rm = a.chip("Tirar", false);
        rm.setOnClickListener(v -> { try { s.put("bgImg", ""); } catch (Throwable ignored) { } save(); apply(); build(section); });
        bgr.addView(rm, lpLeft());
      }
      for (int col : BG_COLORS) {
        View sw2 = new View(a); sw2.setBackground(a.round(col, 6));
        if (s.optInt("bg") == col) { android.graphics.drawable.GradientDrawable g = a.round(col, 6); g.setStroke(a.dp(2), Color.WHITE); sw2.setBackground(g); }
        sw2.setOnClickListener(v -> { try { s.put("bg", col); } catch (Throwable ignored) { } save(); apply(); build(section); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.dp(30), a.dp(30)); lp.leftMargin = a.dp(6); bgr.addView(sw2, lp);
      }
      HorizontalScrollView bhs = new HorizontalScrollView(a); bhs.setHorizontalScrollBarEnabled(false); bhs.addView(bgr); box.addView(bhs);
    }

    TextView ll = a.text("Por cima", 12, MainActivity.DIM); ll.setPadding(0, a.dp(12), 0, 0); box.addView(ll);
    JSONArray ls = layers();
    for (int i = 0; i < ls.length(); i++) {
      final int ix = i;
      JSONObject l = ls.optJSONObject(i);
      LinearLayout r = new LinearLayout(a); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(0, a.dp(8), 0, 0);
      String label = isVid(l) ? "🎬  Vídeo" : isImg(l) ? "🖼  Imagem" : "T  " + l.optString("txt").replace("\n", " ");
      if (l.optInt("anim", 0) > 0) label = "✨ " + label;
      if (label.length() > 28) label = label.substring(0, 27) + "…";
      TextView name = a.text(label, 14, l.optBoolean("on", true) ? MainActivity.INK : MainActivity.DIM);
      if (isText(l)) name.setTypeface(typeface(l));
      name.setOnClickListener(v -> editLayer(ix));
      r.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
      r.addView(mini(l.optBoolean("on", true) ? "👁" : "—", () -> { try { l.put("on", !l.optBoolean("on", true)); } catch (Throwable ignored) { } save(); apply(); build(section); }));
      r.addView(mini("✎", () -> editLayer(ix)));
      r.addView(mini("↑", () -> move(ix, -1)));
      r.addView(mini("✕", () -> { ls.remove(ix); sel = -1; save(); apply(); build(section); }));
      box.addView(r);
    }
    if (ls.length() == 0) { TextView e = a.text("Nenhum vídeo, texto ou imagem nesta cena.", 12, MainActivity.DIM); e.setPadding(0, a.dp(8), 0, 0); box.addView(e); }

    LinearLayout addr = new LinearLayout(a); addr.setPadding(0, a.dp(12), 0, 0);
    TextView at = a.chip("+ Texto", false);
    at.setOnClickListener(v -> {
      try { ls.put(text("Seu texto aqui", 9, 4.2f, Color.WHITE, 0xC0000000)); } catch (Throwable ignored) { }
      save(); apply(); build(section); editLayer(ls.length() - 1);
    });
    addr.addView(at);
    TextView ai = a.chip("+ Imagem / logo", false);
    ai.setOnClickListener(v -> pickImage("layer"));
    addr.addView(ai, lpLeft());
    TextView av = a.chip("+ Vídeo", false);
    av.setOnClickListener(v -> pickVideo(-1));
    addr.addView(av, lpLeft());
    HorizontalScrollView ahs = new HorizontalScrollView(a); ahs.setHorizontalScrollBarEnabled(false); ahs.addView(addr);
    box.addView(ahs);
    TextView an = a.text("Textos e imagens podem ter animação (letreiro passando, deslizar, surgir…): toque em ✎. Até 3 animados por cena.", 10, MainActivity.DIM);
    an.setPadding(0, a.dp(8), 0, 0); box.addView(an);
  }

  LinearLayout.LayoutParams lpLeft() { LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.leftMargin = a.dp(6); return lp; }

  interface BoolSet { void s(boolean v); }

  TextView toggleChip(String name, boolean on, BoolSet set) {
    TextView t = a.chip((on ? "✓ " : "") + name, on);
    final boolean[] st = {on};
    t.setOnClickListener(v -> {
      st[0] = !st[0];
      TextView n = a.chip((st[0] ? "✓ " : "") + name, st[0]);
      t.setText(n.getText()); t.setBackground(n.getBackground()); t.setTextColor(n.getCurrentTextColor()); t.setTypeface(n.getTypeface());
      set.s(st[0]);
    });
    return t;
  }

  void centerCover(JSONObject s) {
    try { s.put("bgX", 0); s.put("bgY", 0); s.put("bgZ", 1); } catch (Throwable ignored) { }
  }

  // ------------------------------------------------------------------ mover / redimensionar com o dedo
  float[] toFrame(float x, float y) {
    int[] fs = frameSize();
    float vw = previewView.getWidth(), vh = previewView.getHeight();
    float k = Math.min(vw / fs[0], vh / fs[1]);
    float dx = (vw - fs[0] * k) / 2f, dy = (vh - fs[1] * k) / 2f;
    return new float[]{(x - dx) / k, (y - dy) / k, fs[0], fs[1], k};
  }

  boolean onPreviewTouch(View v, MotionEvent e) {
    v.getParent().requestDisallowInterceptTouchEvent(true);
    try {
      JSONObject s = scene();
      JSONArray ls = layers();
      float[] f = toFrame(e.getX(), e.getY());
      float W = f[2], H = f[3];
      switch (e.getActionMasked()) {
        case MotionEvent.ACTION_DOWN: {
          sel = -1;
          for (int i = Math.min(rects.size(), ls.length()) - 1; i >= 0; i--) {
            RectF r = rects.get(i);
            if (r != null) { RectF hit = new RectF(r); hit.inset(-W * 0.02f, -H * 0.02f); if (hit.contains(f[0], f[1])) { sel = i; break; } }
          }
          if (sel == -1 && !hasCam(s) && !s.optString("bgImg", "").isEmpty()) sel = -2;
          downX = e.getX(); downY = e.getY();
          dragging = sel != -1;
          clearSnaps();
          if (sel >= 0) {
            RectF r = rects.get(sel);
            startFx = r.centerX() / W; startFy = r.centerY() / H; startRw = r.width() / W; startRh = r.height() / H;
          } else if (sel == -2) {
            startFx = (float) s.optDouble("bgX", 0); startFy = (float) s.optDouble("bgY", 0);
          }
          refreshPreview();
          return true;
        }
        case MotionEvent.ACTION_POINTER_DOWN: {
          if (e.getPointerCount() >= 2) {
            startDist = dist(e);
            if (sel >= 0) {
              JSONObject l = ls.optJSONObject(sel);
              startSize = isText(l) ? (float) l.optDouble("size", 5) : (float) l.optDouble("scale", isVid(l) ? 45 : 25);
            } else if (sel == -2) startSize = (float) s.optDouble("bgZ", 1);
          }
          return true;
        }
        case MotionEvent.ACTION_MOVE: {
          if (sel == -1) return true;
          if (e.getPointerCount() >= 2 && startDist > 10) {
            float k = dist(e) / startDist;
            if (sel >= 0) {
              JSONObject l = ls.optJSONObject(sel);
              if (isText(l)) l.put("size", Math.max(1, Math.min(20, startSize * k)));
              else l.put("scale", Math.max(3, Math.min(100, startSize * k)));
            } else s.put("bgZ", Math.max(0.3, Math.min(5, startSize * k)));
          } else if (e.getPointerCount() == 1) {
            float ddx = (e.getX() - downX) / f[4] / W, ddy = (e.getY() - downY) / f[4] / H;
            boolean before = gCX || gCY || gL || gR || gT || gB;
            if (sel >= 0) {
              float m = Math.min(W, H) * 0.045f;
              float[] c = snap(startFx + ddx, startFy + ddy, startRw, startRh, m / W, m / H);
              JSONObject l = ls.optJSONObject(sel);
              l.put("fx", Math.max(0, Math.min(1, c[0])));
              l.put("fy", Math.max(0, Math.min(1, c[1])));
            } else {
              float bx = startFx + ddx, by = startFy + ddy;
              clearSnaps();
              if (snapOn()) {
                if (Math.abs(bx) < 0.018f) { bx = 0; gCX = true; }
                if (Math.abs(by) < 0.018f) { by = 0; gCY = true; }
              }
              s.put("bgX", Math.max(-1, Math.min(1, bx)));
              s.put("bgY", Math.max(-1, Math.min(1, by)));
            }
            boolean after = gCX || gCY || gL || gR || gT || gB;
            if (after && !before) { try { v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); } catch (Throwable ignored) { } }
          }
          long now = SystemClock.uptimeMillis();
          if (now - lastApply > 45) { lastApply = now; apply(); }
          return true;
        }
        case MotionEvent.ACTION_POINTER_UP: {
          // ao tirar um dedo, recomeça o arraste de onde está
          int keep = e.getActionIndex() == 0 ? 1 : 0;
          downX = e.getX(keep); downY = e.getY(keep);
          if (sel >= 0 && sel < rects.size() && rects.get(sel) != null) {
            RectF r = rects.get(sel);
            startFx = r.centerX() / W; startFy = r.centerY() / H; startRw = r.width() / W; startRh = r.height() / H;
          } else if (sel == -2) { startFx = (float) s.optDouble("bgX", 0); startFy = (float) s.optDouble("bgY", 0); }
          startDist = 0;
          return true;
        }
        case MotionEvent.ACTION_UP:
        case MotionEvent.ACTION_CANCEL: {
          startDist = 0; dragging = false; clearSnaps();
          save(); apply();
          return true;
        }
      }
    } catch (Throwable ignored) { }
    return true;
  }

  void clearSnaps() { gCX = gCY = gL = gR = gT = gB = false; }

  /** Encaixa o centro no meio da tela ou as bordas na margem segura (efeito ímã). */
  float[] snap(float cx, float cy, float rw, float rh, float mx, float my) {
    clearSnaps();
    if (!snapOn()) return new float[]{cx, cy};
    float th = 0.018f;
    if (Math.abs(cx - 0.5f) < th) { cx = 0.5f; gCX = true; }
    else if (Math.abs(cx - rw / 2f - mx) < th) { cx = mx + rw / 2f; gL = true; }
    else if (Math.abs(cx + rw / 2f - (1f - mx)) < th) { cx = 1f - mx - rw / 2f; gR = true; }
    if (Math.abs(cy - 0.5f) < th) { cy = 0.5f; gCY = true; }
    else if (Math.abs(cy - rh / 2f - my) < th) { cy = my + rh / 2f; gT = true; }
    else if (Math.abs(cy + rh / 2f - (1f - my)) < th) { cy = 1f - my - rh / 2f; gB = true; }
    return new float[]{cx, cy};
  }

  /** Linhas-guia da prévia: terços, centro e margem segura; amarelas quando o item encaixa. */
  void drawGuides(Canvas c, int W, int H) {
    if (!guidesOn() && !dragging) return;
    float lw = Math.max(1.5f, W / 400f);
    float m = Math.min(W, H) * 0.045f;
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(lw);
    if (guidesOn()) {
      p.setColor(dragging ? 0x40FFFFFF : 0x26FFFFFF);
      for (int i = 1; i < 3; i++) { c.drawLine(W * i / 3f, 0, W * i / 3f, H, p); c.drawLine(0, H * i / 3f, W, H * i / 3f, p); }
      p.setPathEffect(new DashPathEffect(new float[]{W / 70f, W / 110f}, 0));
      p.setColor(dragging ? 0x99FFFFFF : 0x4DFFFFFF);
      c.drawLine(W / 2f, 0, W / 2f, H, p); c.drawLine(0, H / 2f, W, H / 2f, p);
      p.setColor(dragging ? 0x66FFFFFF : 0x33FFFFFF);
      c.drawRect(m, m, W - m, H - m, p);
      p.setPathEffect(null);
    }
    Paint y = new Paint(Paint.ANTI_ALIAS_FLAG); y.setStyle(Paint.Style.STROKE); y.setStrokeWidth(lw * 2.2f); y.setColor(0xFFFFC21A);
    if (gCX) c.drawLine(W / 2f, 0, W / 2f, H, y);
    if (gCY) c.drawLine(0, H / 2f, W, H / 2f, y);
    if (gL) c.drawLine(m, 0, m, H, y);
    if (gR) c.drawLine(W - m, 0, W - m, H, y);
    if (gT) c.drawLine(0, m, W, m, y);
    if (gB) c.drawLine(0, H - m, W, H - m, y);
    if (gCX && gCY) {   // centro exato: marca no meio
      Paint d = new Paint(Paint.ANTI_ALIAS_FLAG); d.setColor(0xFFFFC21A);
      c.drawCircle(W / 2f, H / 2f, lw * 4, d);
    }
  }

  static float dist(MotionEvent e) {
    float dx = e.getX(0) - e.getX(1), dy = e.getY(0) - e.getY(1);
    return (float) Math.sqrt(dx * dx + dy * dy);
  }

  void refreshPreview() {
    try { int[] fs = frameSize(); if (previewView != null) previewView.setImageBitmap(composePreview(scene(), fs[0], fs[1])); } catch (Throwable ignored) { }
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
      sc.put(scene("Cena " + (sc.length() + 1), SRC_PHONE, 0xFF0B0F17, new JSONArray()));
      data().put("active", sc.length() - 1);
    } catch (Throwable ignored) { }
    save(); apply(); syncCamera(); build(section);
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
              data().put("active", 0); save(); apply(); syncCamera(); build(section);
            }
          } catch (Throwable ignored) { }
        }).show();
  }

  // ------------------------------------------------------------------ edição de um item
  void editLayer(int ix) {
    JSONArray ls = layers();
    JSONObject l = ls.optJSONObject(ix);
    if (l == null) return;
    editing = ix;
    LinearLayout v = a.vbox(); v.setPadding(a.dp(18), a.dp(10), a.dp(18), a.dp(4));
    Runnable live = this::apply;
    String title;

    if (isVid(l)) {
      title = "Vídeo";
      v.addView(label("Como o vídeo aparece"));
      String fit = l.optString("fit", "full");
      String[] fv = {"full", "fitall", "win"};
      int fi = "win".equals(fit) ? 2 : "fitall".equals(fit) ? 1 : 0;
      v.addView(chipGroup(new String[]{"Tela cheia", "Inteiro (com bordas)", "Janela"}, fi, i -> { put(l, "fit", fv[i]); live.run(); }, null));
      v.addView(label("Tamanho da janela (% da largura)"));
      v.addView(seek(10, 100, (int) Math.round(l.optDouble("scale", 45)), x -> { put(l, "scale", x); put(l, "fit", "win"); live.run(); }));
      Switch loop = sw("Repetir sem parar", l.optBoolean("loop", true), on -> { put(l, "loop", on); live.run(); });
      v.addView(loop);
      v.addView(label("Som do vídeo"));
      String sm = soundMode(l);
      String[] sv = {"live", "speaker", "off"};
      int si = "speaker".equals(sm) ? 1 : "off".equals(sm) ? 2 : 0;
      v.addView(chipGroup(new String[]{"🔊 Direto na live", "Alto-falante", "Mudo"}, si, i -> { put(l, "snd", sv[i]); l.remove("sound"); live.run(); }, null));
      v.addView(label("Volume"));
      v.addView(seek(0, 100, l.optInt("vol", 80), x -> { put(l, "vol", x); live.run(); }));
      TextView note = a.text("Direto na live: o som do vídeo entra limpo na transmissão e na gravação. Com o microfone do celular desligado nesta cena, ele também toca no alto-falante para você ouvir (sem vazar para a live).", 10, MainActivity.DIM);
      note.setPadding(0, a.dp(6), 0, a.dp(6)); v.addView(note);
      LinearLayout br = new LinearLayout(a);
      TextView swap = a.chip("Trocar vídeo", false);
      swap.setOnClickListener(x -> { if (dlg != null) dlg.dismiss(); pickVideo(ix); });
      br.addView(swap);
      TextView ce = a.chip("⊕ Centralizar", false);
      ce.setOnClickListener(x -> { put(l, "fx", 0.5); put(l, "fy", 0.5); live.run(); });
      br.addView(ce, lpLeft());
      TextView rs = a.chip("⟲ Do começo", false);
      rs.setOnClickListener(x -> {
        try { if (player != null) { player.seekTo(0); player.start(); } } catch (Throwable ignored) { }
        if (vidToLive) startVideoAudio(vaudio != null ? vaudio.volume : 1f);
      });
      br.addView(rs, lpLeft());
      v.addView(br);
    } else if (isImg(l)) {
      title = "Imagem";
      v.addView(label("Tamanho (% da largura)"));
      v.addView(seek(3, 100, (int) Math.round(l.optDouble("scale", 25)), x -> { put(l, "scale", x); live.run(); }));
      v.addView(label("Transparência"));
      v.addView(seek(10, 100, l.optInt("alpha", 100), x -> { put(l, "alpha", x); live.run(); }));
      addAnimControls(v, l, live);
      LinearLayout br = new LinearLayout(a);
      TextView swap = a.chip("Trocar imagem", false);
      swap.setOnClickListener(x -> { if (dlg != null) dlg.dismiss(); pickImage("swap"); });
      br.addView(swap);
      TextView ce = a.chip("⊕ Centralizar", false);
      ce.setOnClickListener(x -> { put(l, "fx", 0.5); put(l, "fy", 0.5); live.run(); });
      br.addView(ce, lpLeft());
      v.addView(br);
      addPositionGrid(v, l, live, false);
    } else {
      title = "Texto";
      EditText e = new EditText(a);
      e.setText(l.optString("txt")); e.setTextColor(Color.WHITE); e.setHint("Texto (pode ter várias linhas)");
      e.setTypeface(typeface(l));
      e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
      e.addTextChangedListener(a.watcher(x -> { put(l, "txt", e.getText().toString()); live.run(); }));
      v.addView(e);

      v.addView(label("Fonte"));
      ArrayList<String[]> all = new ArrayList<>();
      for (String[] f : FONTS) all.add(f);
      for (File f : importedFonts()) all.add(new String[]{f.getName().replaceAll("(?i)\\.(ttf|otf)$", ""), f.getAbsolutePath()});
      String curFont = l.optString("font", "sans-serif");
      int fi = 0;
      String[] names = new String[all.size()];
      Typeface[] faces = new Typeface[all.size()];
      for (int i = 0; i < all.size(); i++) {
        names[i] = all.get(i)[0];
        if (all.get(i)[1].equals(curFont)) fi = i;
        try { faces[i] = all.get(i)[1].startsWith("/") ? Typeface.createFromFile(all.get(i)[1]) : Typeface.create(all.get(i)[1], Typeface.NORMAL); } catch (Throwable ignored) { }
      }
      v.addView(chipGroup(names, fi, i -> { put(l, "font", all.get(i)[1]); e.setTypeface(typeface(l)); live.run(); }, faces));
      TextView imp = a.chip("+ Importar fonte (.ttf / .otf)", false);
      imp.setOnClickListener(x -> { if (dlg != null) dlg.dismiss(); pickFont(); });
      LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-2, -2); ilp.topMargin = a.dp(6);
      v.addView(imp, ilp);

      v.addView(label("Estilo"));
      int st = l.optInt("fst", Typeface.BOLD), si = 1;
      for (int i = 0; i < STYLES.length; i++) if (STYLES[i] == st) si = i;
      v.addView(chipGroup(STYLE_NAMES, si, i -> { put(l, "fst", STYLES[i]); e.setTypeface(typeface(l)); live.run(); }, null));

      v.addView(label("Tamanho"));
      v.addView(seek(10, 140, (int) Math.round(l.optDouble("size", 5) * 10), x -> { put(l, "size", x / 10.0); live.run(); }));
      v.addView(label("Cor do texto"));
      v.addView(colorRow(TEXT_COLORS, l.optInt("color", Color.WHITE), col -> { put(l, "color", col); live.run(); }));
      v.addView(label("Fundo do texto"));
      int bi = 0;
      for (int i = 0; i < BOX_COLORS.length; i++) if (BOX_COLORS[i] == l.optInt("box", 0)) bi = i;
      v.addView(chipGroup(BOX_NAMES, bi, i -> { put(l, "box", BOX_COLORS[i]); live.run(); }, null));
      addAnimControls(v, l, live);
      TextView ce = a.chip("⊕ Centralizar na tela", false);
      ce.setOnClickListener(x -> { put(l, "fx", 0.5); put(l, "fy", 0.5); live.run(); });
      LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2); clp.topMargin = a.dp(10);
      v.addView(ce, clp);
      addPositionGrid(v, l, live, true);
    }

    android.widget.ScrollView sv = new android.widget.ScrollView(a); sv.addView(v);
    dlg = new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(title).setView(sv)
        .setPositiveButton("Pronto", (d, w) -> { save(); apply(); build(section); })
        .setOnDismissListener(d -> { save(); apply(); if (section != null) build(section); })
        .show();
  }

  void addAnimControls(LinearLayout v, JSONObject l, Runnable live) {
    v.addView(label("Animação"));
    v.addView(chipGroup(ANIM_NAMES, Math.max(0, Math.min(ANIM_NAMES.length - 1, l.optInt("anim", 0))), i -> {
      put(l, "anim", i);
      animStart = SystemClock.uptimeMillis();
      live.run();
    }, null));
    v.addView(label("Velocidade da animação"));
    v.addView(seek(2, 30, (int) Math.round(l.optDouble("spd", 1) * 10), x -> { put(l, "spd", x / 10.0); live.run(); }));
    TextView n = a.text("A animação aparece na câmera e na live; a prévia acima mostra a posição de partida.", 10, MainActivity.DIM);
    n.setPadding(0, a.dp(2), 0, 0); v.addView(n);
  }

  void addPositionGrid(LinearLayout v, JSONObject l, Runnable live, boolean withBand) {
    v.addView(label("Posição rápida"));
    GridLayout g = new GridLayout(a); g.setColumnCount(withBand ? 4 : 3);
    int n = withBand ? 10 : 9;
    ArrayList<TextView> cs = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      final int pos = i;
      TextView c = a.chip(i == 9 ? "Faixa" : POS_NAMES[i], l.optInt("pos", 4) == i && !l.has("fx"));
      cs.add(c);
      c.setOnClickListener(x -> {
        try { l.put("pos", pos); l.remove("fx"); l.remove("fy"); } catch (Throwable ignored) { }
        for (int k = 0; k < cs.size(); k++) restyle(cs.get(k), k == pos);
        live.run();
      });
      GridLayout.LayoutParams lp = new GridLayout.LayoutParams(); lp.setMargins(a.dp(3), a.dp(3), a.dp(3), a.dp(3)); lp.width = a.dp(i == 9 ? 70 : 52);
      g.addView(c, lp);
    }
    v.addView(g);
  }

  static void put(JSONObject o, String k, Object v) { try { o.put(k, v); } catch (Throwable ignored) { } }

  TextView label(String s) { TextView t = a.text(s, 12, MainActivity.DIM); t.setPadding(0, a.dp(12), 0, a.dp(4)); return t; }

  Switch sw(String name, boolean on, BoolSet set) {
    Switch s = new Switch(a); s.setText(name); s.setTextColor(MainActivity.INK); s.setTextSize(14);
    s.setChecked(on); s.setPadding(0, a.dp(8), 0, 0);
    s.setOnCheckedChangeListener((x, c) -> set.s(c));
    return s;
  }

  void restyle(TextView t, boolean on) {
    t.setBackground(a.round(on ? Views.BLUE : MainActivity.CHIP, 8));
    t.setTextColor(on ? Color.WHITE : MainActivity.INK);
  }

  /** Fileira de opções em que só uma fica marcada (marcação atualiza na hora). */
  View chipGroup(String[] names, int cur, IntSet on, Typeface[] faces) {
    LinearLayout r = new LinearLayout(a);
    ArrayList<TextView> cs = new ArrayList<>();
    for (int i = 0; i < names.length; i++) {
      final int ix = i;
      TextView c = a.chip(names[i], i == cur);
      if (faces != null && faces[i] != null) c.setTypeface(faces[i]);
      cs.add(c);
      c.setOnClickListener(x -> { for (int k = 0; k < cs.size(); k++) restyle(cs.get(k), k == ix); on.s(ix); });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.rightMargin = a.dp(6); r.addView(c, lp);
    }
    HorizontalScrollView h = new HorizontalScrollView(a); h.setHorizontalScrollBarEnabled(false); h.addView(r);
    return h;
  }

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
    ArrayList<View> vs = new ArrayList<>();
    for (int col : cols) {
      View sw = new View(a);
      sw.setBackground(swatch(col, col == cur));
      vs.add(sw);
      sw.setOnClickListener(x -> { for (int k = 0; k < vs.size(); k++) vs.get(k).setBackground(swatch(cols[k], cols[k] == col)); on.s(col); });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.dp(32), a.dp(32)); lp.rightMargin = a.dp(8); r.addView(sw, lp);
    }
    return r;
  }

  android.graphics.drawable.GradientDrawable swatch(int col, boolean on) {
    android.graphics.drawable.GradientDrawable g = a.round(col, 16);
    g.setStroke(a.dp(on ? 3 : 1), on ? Views.BLUE : 0x55FFFFFF);
    return g;
  }

  // ------------------------------------------------------------------ fontes importadas
  File fontDir() { File d = new File(a.getFilesDir(), "fonts"); d.mkdirs(); return d; }

  ArrayList<File> importedFonts() {
    ArrayList<File> out = new ArrayList<>();
    File[] fs = fontDir().listFiles();
    if (fs != null) {
      java.util.Arrays.sort(fs, (x, y) -> Long.compare(x.lastModified(), y.lastModified()));
      for (File f : fs) { String n = f.getName().toLowerCase(java.util.Locale.ROOT); if (n.endsWith(".ttf") || n.endsWith(".otf")) out.add(f); }
    }
    return out;
  }

  void pickFont() {
    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
    i.addCategory(Intent.CATEGORY_OPENABLE);
    i.setType("*/*");
    try { a.startActivityForResult(i, REQ_FONT); } catch (Throwable e) { a.toast("Não achei um gerenciador de arquivos."); }
  }

  void onFontPicked(Uri u) {
    try {
      String name = null;
      try (android.database.Cursor c = a.getContentResolver().query(u, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
        if (c != null && c.moveToFirst()) name = c.getString(0);
      } catch (Throwable ignored) { }
      if (name == null) name = "fonte_" + System.currentTimeMillis() + ".ttf";
      name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
      String low = name.toLowerCase(java.util.Locale.ROOT);
      if (!low.endsWith(".ttf") && !low.endsWith(".otf")) { a.toast("Escolha um arquivo de fonte .ttf ou .otf."); reopenEditor(); return; }
      File f = new File(fontDir(), name);
      try (InputStream in = a.getContentResolver().openInputStream(u); OutputStream out = new FileOutputStream(f)) {
        byte[] buf = new byte[65536]; int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
      }
      Typeface t = Typeface.createFromFile(f);
      if (t == null) { f.delete(); a.toast("Essa fonte não abriu."); reopenEditor(); return; }
      if (editing >= 0 && editing < layers().length() && isText(layers().optJSONObject(editing))) put(layers().optJSONObject(editing), "font", f.getAbsolutePath());
      fonts.clear();
      a.toast("Fonte " + name + " instalada");
      save(); apply();
      reopenEditor();
    } catch (Throwable e) {
      a.toast("Não consegui instalar a fonte: " + e.getMessage());
    }
  }

  void reopenEditor() { if (editing >= 0 && editing < layers().length()) editLayer(editing); }

  // ------------------------------------------------------------------ imagens e vídeos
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
      if ("bg".equals(pickTarget)) {
        // capa nova sempre entra centralizada (meio e laterais) e preenchendo a tela
        scene().put("bgImg", path);
        centerCover(scene());
      } else if ("swap".equals(pickTarget) && editing >= 0 && editing < layers().length()) {
        layers().optJSONObject(editing).put("path", path);
      } else {
        // imagem nova entra no centro da tela; depois é só arrastar com as linhas-guia
        layers().put(new JSONObject().put("t", "img").put("path", path).put("pos", 4).put("fx", 0.5).put("fy", 0.5).put("scale", 40).put("alpha", 100).put("on", true));
      }
      save(); apply(); if (section != null) build(section);
      if ("swap".equals(pickTarget)) reopenEditor();
    } catch (Throwable e) {
      a.toast("Erro ao adicionar imagem: " + e.getMessage());
    }
  }

  void pickVideo(int replace) {
    editing = replace;
    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
    i.addCategory(Intent.CATEGORY_OPENABLE);
    i.setType("video/*");
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
    try { a.startActivityForResult(i, REQ_VID); } catch (Throwable e) { a.toast("Não achei a galeria de vídeos."); }
  }

  void onVideoPicked(Uri u) {
    try {
      try { a.getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Throwable ignored) { }
      int vw = 16, vh = 9;
      String thumb = "";
      MediaMetadataRetriever r = new MediaMetadataRetriever();
      try {
        r.setDataSource(a, u);
        vw = Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
        vh = Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
        String rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
        if (rot != null && (rot.equals("90") || rot.equals("270"))) { int t = vw; vw = vh; vh = t; }
        Bitmap fr = r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
        if (fr != null) {
          float k = 720f / Math.max(fr.getWidth(), fr.getHeight());
          if (k < 1f) fr = Bitmap.createScaledBitmap(fr, Math.round(fr.getWidth() * k), Math.round(fr.getHeight() * k), true);
          File dir = new File(a.getFilesDir(), "studio"); dir.mkdirs();
          File f = new File(dir, "thumb_" + System.currentTimeMillis() + ".jpg");
          try (FileOutputStream out = new FileOutputStream(f)) { fr.compress(Bitmap.CompressFormat.JPEG, 85, out); }
          thumb = f.getAbsolutePath();
        }
      } catch (Throwable ignored) {
      } finally { try { r.release(); } catch (Throwable ignored) { } }
      JSONArray ls = layers();
      JSONObject l;
      if (editing >= 0 && editing < ls.length() && isVid(ls.optJSONObject(editing))) l = ls.optJSONObject(editing);
      else {
        // um vídeo por cena: se já tem, troca
        l = activeVideo(scene());
        if (l == null) {
          l = new JSONObject().put("t", "vid").put("fit", "full").put("scale", 45).put("fx", 0.5).put("fy", 0.5)
              .put("loop", true).put("snd", "live").put("vol", 80).put("on", true);
          // o vídeo vai para o começo da lista (fica por trás dos textos)
          JSONArray nl = new JSONArray(); nl.put(l);
          for (int i = 0; i < ls.length(); i++) nl.put(ls.get(i));
          scene().put("layers", nl);
          scene().put("mic", false);   // vídeo novo: microfone do celular desligado nesta cena (o som vem do vídeo)
        }
      }
      l.put("uri", u.toString()).put("vw", vw).put("vh", vh).put("thumb", thumb);
      save(); apply(); if (section != null) build(section);
      a.toast("Vídeo adicionado à cena \"" + scene().optString("name") + "\". O som dele vai direto para a live" + (scene().optBoolean("mic", true) ? "." : " e o microfone do celular foi desligado nesta cena."));
    } catch (Throwable e) {
      a.toast("Erro ao adicionar vídeo: " + e.getMessage());
    }
  }
}
