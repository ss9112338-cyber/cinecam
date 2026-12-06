package com.cinecam.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/** Componentes desenhados à mão da interface do JDCamera. */
public final class Views {
  private Views() { }

  static final int ACC = 0xFFFFB020;
  static final int BLUE = 0xFF2F8CFF;
  static final int INK = 0xFFF2F2F2;
  static final int DIM = 0xFF8C93A3;

  static float dp(Context c, float v) { return v * c.getResources().getDisplayMetrics().density; }

  // =====================================================================
  /** Régua com agulha: valores fixos, a agulha anda (como em câmeras de cinema). */
  public static class RulerView extends View {
    public interface Listener { void onPos(float pos); }
    final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG), lab = new Paint(Paint.ANTI_ALIAS_FLAG),
        big = new Paint(Paint.ANTI_ALIAS_FLAG), needle = new Paint(Paint.ANTI_ALIAS_FLAG);
    float pos = 0.5f;
    String[] labels = new String[0];
    float[] labelPos = new float[0];
    String value = "";
    boolean auto = false;
    Listener listener;

    public RulerView(Context c) {
      super(c);
      tick.setColor(0x99FFFFFF); tick.setStrokeWidth(dp(c, 1.2f));
      lab.setColor(0xCCFFFFFF); lab.setTextSize(dp(c, 11)); lab.setTextAlign(Paint.Align.CENTER);
      big.setColor(INK); big.setTextSize(dp(c, 20)); big.setTextAlign(Paint.Align.CENTER);
      big.setTypeface(Typeface.DEFAULT_BOLD);
      needle.setColor(ACC); needle.setStrokeWidth(dp(c, 2.5f));
    }

    public void setScale(String[] labels, float[] positions) { this.labels = labels; this.labelPos = positions; invalidate(); }
    public void setPos(float p) { pos = Math.max(0, Math.min(1, p)); invalidate(); }
    public void setValue(String v, boolean isAuto) { value = v; auto = isAuto; invalidate(); }
    public void setListener(Listener l) { listener = l; }

    float pad() { return dp(getContext(), 22); }

    @Override protected void onDraw(Canvas c) {
      float w = getWidth(), h = getHeight(), p = pad(), span = w - 2 * p;
      float base = h - dp(getContext(), 8);
      int n = 60;
      for (int i = 0; i <= n; i++) {
        float x = p + span * i / n;
        float len = (i % 5 == 0) ? dp(getContext(), 14) : dp(getContext(), 7);
        c.drawLine(x, base, x, base - len, tick);
      }
      for (int i = 0; i < labels.length && i < labelPos.length; i++) {
        if (labelPos[i] < -0.01f || labelPos[i] > 1.01f) continue;
        float x = p + span * labelPos[i];
        if (Math.abs(x - (p + span * pos)) < dp(getContext(), 26)) continue;
        c.drawText(labels[i], x, base - dp(getContext(), 20), lab);
      }
      float nx = p + span * pos;
      c.drawLine(nx, base + dp(getContext(), 2), nx, base - dp(getContext(), 30), needle);
      big.setColor(auto ? INK : ACC);
      float tx = Math.max(p + dp(getContext(), 30), Math.min(w - p - dp(getContext(), 30), nx));
      c.drawText(value, tx, base - dp(getContext(), 36), big);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
      if (e.getAction() == MotionEvent.ACTION_DOWN || e.getAction() == MotionEvent.ACTION_MOVE) {
        getParent().requestDisallowInterceptTouchEvent(true);
        float p = pad(), span = getWidth() - 2 * p;
        pos = Math.max(0, Math.min(1, (e.getX() - p) / span));
        if (listener != null) listener.onPos(pos);
        invalidate();
        return true;
      }
      return true;
    }
  }

  // =====================================================================
  /** Histograma RGB (como o Rec.709 do vídeo). */
  public static class HistogramView extends View {
    final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), t = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint();
    final Paint[] ch = new Paint[3];
    volatile int[][] data = new int[3][64];

    public HistogramView(Context c) {
      super(c);
      bg.setColor(0xB30E121A);
      t.setColor(INK); t.setTextSize(dp(c, 9)); t.setTypeface(Typeface.DEFAULT_BOLD);
      line.setColor(0x55FFFFFF); line.setStrokeWidth(1);
      int[] cols = {0xB0FF4040, 0xB040FF60, 0xB04080FF};
      for (int i = 0; i < 3; i++) { ch[i] = new Paint(Paint.ANTI_ALIAS_FLAG); ch[i].setColor(cols[i]); ch[i].setStyle(Paint.Style.FILL); }
    }

    public void setData(int[][] d) { data = d; postInvalidate(); }

    @Override protected void onDraw(Canvas c) {
      float w = getWidth(), h = getHeight(), r = dp(getContext(), 8);
      c.drawRoundRect(new RectF(0, 0, w, h), r, r, bg);
      c.drawText("Rec.709", dp(getContext(), 8), dp(getContext(), 13), t);
      float x0 = dp(getContext(), 8), y0 = dp(getContext(), 18), x1 = w - dp(getContext(), 8), y1 = h - dp(getContext(), 6);
      c.drawLine(x0, y1, x1, y1, line);
      int[][] d = data;
      int max = 1;
      for (int[] a : d) for (int v : a) max = Math.max(max, v);
      for (int k = 0; k < 3; k++) {
        Path p = new Path();
        p.moveTo(x0, y1);
        int n = d[k].length;
        for (int i = 0; i < n; i++) {
          float x = x0 + (x1 - x0) * i / (n - 1f);
          float y = y1 - (y1 - y0) * (float) Math.sqrt(d[k][i] / (float) max);
          p.lineTo(x, y);
        }
        p.lineTo(x1, y1); p.close();
        c.drawPath(p, ch[k]);
      }
    }
  }

  // =====================================================================
  /** Medidores de áudio de 2 canais, escala -45 a +3 dB. */
  public static class MeterView extends View {
    final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), t = new Paint(Paint.ANTI_ALIAS_FLAG), s = new Paint(Paint.ANTI_ALIAS_FLAG), b = new Paint();
    volatile float l = -60, rr = -60;
    float pl = -60, pr = -60; long pt = 0;
    String title = "Áudio";

    public MeterView(Context c) {
      super(c);
      bg.setColor(0xB30E121A);
      t.setColor(INK); t.setTextSize(dp(c, 9)); t.setTypeface(Typeface.DEFAULT_BOLD);
      s.setColor(INK); s.setTextSize(dp(c, 8)); s.setTextAlign(Paint.Align.CENTER);
    }

    public void setLevels(float leftDb, float rightDb) { l = leftDb; rr = rightDb; postInvalidate(); }

    float xOf(float db, float x0, float x1) { return x0 + (x1 - x0) * (Math.max(-45, Math.min(3, db)) + 45) / 48f; }

    void bar(Canvas c, float db, float peak, float x0, float x1, float y, float bh) {
      float[] edges = {-45, -20, -6, 0, 3};
      int[] dark = {0xFF1E4D1E, 0xFF1E4D1E, 0xFF4D4A1E, 0xFF4D1E1E};
      int[] lit = {0xFF39E639, 0xFF39E639, 0xFFF2E13A, 0xFFFF3B3B};
      for (int i = 0; i < 4; i++) {
        float a = xOf(edges[i], x0, x1), z = xOf(edges[i + 1], x0, x1);
        b.setColor(dark[i]); c.drawRect(a, y, z - 1, y + bh, b);
        if (db > edges[i]) { b.setColor(lit[i]); c.drawRect(a, y, Math.min(z - 1, xOf(db, x0, x1)), y + bh, b); }
      }
      if (peak > -45) { b.setColor(Color.WHITE); float px = xOf(peak, x0, x1); c.drawRect(px - 1.5f, y, px + 1.5f, y + bh, b); }
    }

    @Override protected void onDraw(Canvas c) {
      float w = getWidth(), h = getHeight(), r = dp(getContext(), 8);
      c.drawRoundRect(new RectF(0, 0, w, h), r, r, bg);
      c.drawText(title, dp(getContext(), 8), dp(getContext(), 13), t);
      float x0 = dp(getContext(), 18), x1 = w - dp(getContext(), 8);
      float bh = dp(getContext(), 7), y = dp(getContext(), 19);
      long now = System.currentTimeMillis();
      if (l > pl || now - pt > 1500) { pl = l; pt = now; }
      if (rr > pr || now - pt > 1500) { pr = rr; }
      c.drawText("1", dp(getContext(), 10), y + bh, s);
      bar(c, l, pl, x0, x1, y, bh);
      c.drawText("2", dp(getContext(), 10), y + 2 * bh + dp(getContext(), 3), s);
      bar(c, rr, pr, x0, x1, y + bh + dp(getContext(), 3), bh);
      float ty = y + 2 * bh + dp(getContext(), 14);
      for (int v : new int[]{-45, -30, -20, -10, -6, -3, 0, 3}) c.drawText(String.valueOf(v), xOf(v, x0, x1), ty, s);
    }
  }

  // =====================================================================
  /** Ícones vetoriais simples desenhados no Canvas. */
  public static class IconView extends View {
    public static final int FOCUS = 1, LUT = 2, LENS = 3, EV = 4, AE = 5, GUIDES = 6, CAMERA = 7, MEDIA = 8, LIVE = 9, GEAR = 10,
        FLIP = 11, TORCH = 12, LOCK = 13, IMPORT = 14, SUN = 15, CLOUD = 16, SHADE = 17, BULB = 18, FLUO = 19, MIC = 20, FACE = 21;
    final int type;
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), f = new Paint(Paint.ANTI_ALIAS_FLAG);
    int color = INK;
    String badge = null;
    boolean active = false;

    public IconView(Context c, int type) {
      super(c);
      this.type = type;
      p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(c, 2)); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
      f.setStyle(Paint.Style.FILL); f.setTextAlign(Paint.Align.CENTER); f.setTypeface(Typeface.DEFAULT_BOLD);
    }

    public void setColor(int c) { color = c; invalidate(); }
    public void setBadge(String b) { badge = b; invalidate(); }
    public void setActive(boolean a) { active = a; invalidate(); }

    @Override protected void onDraw(Canvas c) {
      float w = getWidth(), h = getHeight(), s = Math.min(w, h) * 0.62f, cx = w / 2, cy = h / 2;
      if (badge != null) cx -= s * 0.18f;
      int col = active ? ACC : color;
      p.setColor(col); f.setColor(col);
      float r = s / 2;
      switch (type) {
        case FOCUS: {
          float a = r, k = r * 0.35f;
          c.drawLine(cx - a, cy - a + k, cx - a, cy - a, p); c.drawLine(cx - a, cy - a, cx - a + k, cy - a, p);
          c.drawLine(cx + a - k, cy - a, cx + a, cy - a, p); c.drawLine(cx + a, cy - a, cx + a, cy - a + k, p);
          c.drawLine(cx - a, cy + a - k, cx - a, cy + a, p); c.drawLine(cx - a, cy + a, cx - a + k, cy + a, p);
          c.drawLine(cx + a - k, cy + a, cx + a, cy + a, p); c.drawLine(cx + a, cy + a, cx + a, cy + a - k, p);
          c.drawCircle(cx, cy, r * 0.28f, p);
          break;
        }
        case LUT: {
          c.drawRoundRect(new RectF(cx - r, cy - r * 0.62f, cx + r, cy + r * 0.62f), r * 0.25f, r * 0.25f, p);
          f.setTextSize(r * 0.62f); c.drawText("LUT", cx, cy + r * 0.22f, f);
          break;
        }
        case LENS: {
          f.setColor(0xFF1B2230); c.drawCircle(cx, cy, r, f);
          p.setColor(0xFF59627A); c.drawCircle(cx, cy, r, p);
          f.setColor(active ? ACC : 0xFF3A4560); c.drawCircle(cx, cy, r * 0.55f, f);
          f.setColor(0x88FFFFFF); c.drawCircle(cx - r * 0.18f, cy - r * 0.18f, r * 0.12f, f);
          break;
        }
        case EV: {
          c.drawRoundRect(new RectF(cx - r, cy - r, cx + r, cy + r), r * 0.3f, r * 0.3f, p);
          Path t = new Path(); t.moveTo(cx - r, cy + r); t.lineTo(cx + r, cy - r); t.lineTo(cx - r, cy - r); t.close();
          c.drawPath(t, f);
          c.drawLine(cx + r * 0.25f, cy + r * 0.55f, cx + r * 0.75f, cy + r * 0.55f, p);
          p.setColor(0xFF0E121A);
          c.drawLine(cx - r * 0.7f, cy - r * 0.5f, cx - r * 0.2f, cy - r * 0.5f, p);
          c.drawLine(cx - r * 0.45f, cy - r * 0.75f, cx - r * 0.45f, cy - r * 0.25f, p);
          p.setColor(col);
          break;
        }
        case AE: {
          c.drawRoundRect(new RectF(cx - r, cy - r * 0.75f, cx + r, cy + r * 0.75f), r * 0.35f, r * 0.35f, p);
          c.drawCircle(cx, cy, r * 0.3f, p);
          break;
        }
        case GUIDES: {
          float k = r * 0.4f;
          c.drawLine(cx - r, cy - r * 0.7f + k, cx - r, cy - r * 0.7f, p); c.drawLine(cx - r, cy - r * 0.7f, cx - r + k, cy - r * 0.7f, p);
          c.drawLine(cx + r - k, cy - r * 0.7f, cx + r, cy - r * 0.7f, p); c.drawLine(cx + r, cy - r * 0.7f, cx + r, cy - r * 0.7f + k, p);
          c.drawLine(cx - r, cy + r * 0.7f - k, cx - r, cy + r * 0.7f, p); c.drawLine(cx - r, cy + r * 0.7f, cx - r + k, cy + r * 0.7f, p);
          c.drawLine(cx + r - k, cy + r * 0.7f, cx + r, cy + r * 0.7f, p); c.drawLine(cx + r, cy + r * 0.7f, cx + r, cy + r * 0.7f - k, p);
          break;
        }
        case CAMERA: {
          c.drawRoundRect(new RectF(cx - r, cy - r * 0.55f, cx + r * 0.35f, cy + r * 0.55f), r * 0.2f, r * 0.2f, p);
          Path t = new Path(); t.moveTo(cx + r * 0.35f, cy - r * 0.1f); t.lineTo(cx + r, cy - r * 0.45f); t.lineTo(cx + r, cy + r * 0.45f); t.lineTo(cx + r * 0.35f, cy + r * 0.1f);
          c.drawPath(t, p);
          break;
        }
        case MEDIA: {
          c.drawRoundRect(new RectF(cx - r, cy - r * 0.7f, cx + r, cy + r * 0.7f), r * 0.15f, r * 0.15f, p);
          Path t = new Path(); t.moveTo(cx - r * 0.25f, cy - r * 0.35f); t.lineTo(cx + r * 0.4f, cy); t.lineTo(cx - r * 0.25f, cy + r * 0.35f); t.close();
          c.drawPath(t, f);
          for (int i = -2; i <= 2; i++) { c.drawPoint(cx - r * 0.8f, cy + i * r * 0.28f, p); c.drawPoint(cx + r * 0.8f, cy + i * r * 0.28f, p); }
          break;
        }
        case LIVE: {
          c.drawCircle(cx, cy, r * 0.18f, f);
          RectF a = new RectF(cx - r * 0.55f, cy - r * 0.55f, cx + r * 0.55f, cy + r * 0.55f);
          RectF b = new RectF(cx - r, cy - r, cx + r, cy + r);
          c.drawArc(a, -45, 90, false, p); c.drawArc(a, 135, 90, false, p);
          c.drawArc(b, -45, 90, false, p); c.drawArc(b, 135, 90, false, p);
          break;
        }
        case GEAR: {
          c.drawCircle(cx, cy, r * 0.32f, p);
          c.drawCircle(cx, cy, r * 0.68f, p);
          for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2 * i / 8;
            c.drawLine(cx + (float) Math.cos(a) * r * 0.68f, cy + (float) Math.sin(a) * r * 0.68f,
                cx + (float) Math.cos(a) * r, cy + (float) Math.sin(a) * r, p);
          }
          break;
        }
        case FLIP: {
          RectF a = new RectF(cx - r * 0.75f, cy - r * 0.75f, cx + r * 0.75f, cy + r * 0.75f);
          c.drawArc(a, 200, 140, false, p); c.drawArc(a, 20, 140, false, p);
          c.drawLine(cx + r * 0.7f, cy - r * 0.3f, cx + r * 0.85f, cy - r * 0.6f, p);
          c.drawLine(cx - r * 0.7f, cy + r * 0.3f, cx - r * 0.85f, cy + r * 0.6f, p);
          break;
        }
        case TORCH: {
          Path t = new Path(); t.moveTo(cx + r * 0.15f, cy - r); t.lineTo(cx - r * 0.55f, cy + r * 0.1f); t.lineTo(cx, cy + r * 0.1f);
          t.lineTo(cx - r * 0.15f, cy + r); t.lineTo(cx + r * 0.55f, cy - r * 0.1f); t.lineTo(cx, cy - r * 0.1f); t.close();
          c.drawPath(t, p);
          break;
        }
        case LOCK: {
          c.drawRoundRect(new RectF(cx - r * 0.6f, cy - r * 0.1f, cx + r * 0.6f, cy + r * 0.8f), r * 0.15f, r * 0.15f, p);
          c.drawArc(new RectF(cx - r * 0.4f, cy - r * 0.8f, cx + r * 0.4f, cy + r * 0.2f), 180, 180, false, p);
          break;
        }
        case IMPORT: {
          c.drawLine(cx, cy - r, cx, cy + r * 0.3f, p);
          c.drawLine(cx - r * 0.4f, cy - r * 0.1f, cx, cy + r * 0.3f, p); c.drawLine(cx + r * 0.4f, cy - r * 0.1f, cx, cy + r * 0.3f, p);
          c.drawLine(cx - r * 0.8f, cy + r * 0.8f, cx + r * 0.8f, cy + r * 0.8f, p);
          break;
        }
        case SUN: case BULB: {
          c.drawCircle(cx, cy, r * 0.38f, p);
          for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2 * i / 8;
            float out = type == SUN ? 0.95f : 0.75f;
            c.drawLine(cx + (float) Math.cos(a) * r * 0.6f, cy + (float) Math.sin(a) * r * 0.6f,
                cx + (float) Math.cos(a) * r * out, cy + (float) Math.sin(a) * r * out, p);
          }
          break;
        }
        case CLOUD: {
          c.drawCircle(cx - r * 0.35f, cy + r * 0.1f, r * 0.38f, p);
          c.drawCircle(cx + r * 0.15f, cy - r * 0.15f, r * 0.5f, p);
          c.drawLine(cx - r * 0.7f, cy + r * 0.48f, cx + r * 0.6f, cy + r * 0.48f, p);
          break;
        }
        case SHADE: {
          Path t = new Path(); t.moveTo(cx - r * 0.8f, cy + r * 0.6f); t.lineTo(cx - r * 0.8f, cy - r * 0.3f); t.lineTo(cx, cy - r * 0.8f);
          t.lineTo(cx + r * 0.8f, cy - r * 0.3f); t.lineTo(cx + r * 0.8f, cy + r * 0.6f); t.close();
          c.drawPath(t, p);
          break;
        }
        case FLUO: {
          c.drawRoundRect(new RectF(cx - r, cy - r * 0.25f, cx + r, cy + r * 0.25f), r * 0.25f, r * 0.25f, p);
          for (int i = -1; i <= 1; i++) c.drawLine(cx + i * r * 0.5f, cy + r * 0.45f, cx + i * r * 0.5f, cy + r * 0.8f, p);
          break;
        }
        case MIC: {
          c.drawRoundRect(new RectF(cx - r * 0.3f, cy - r, cx + r * 0.3f, cy + r * 0.25f), r * 0.3f, r * 0.3f, p);
          c.drawArc(new RectF(cx - r * 0.6f, cy - r * 0.4f, cx + r * 0.6f, cy + r * 0.6f), 0, 180, false, p);
          c.drawLine(cx, cy + r * 0.6f, cx, cy + r, p);
          break;
        }
        case FACE: {
          // cantos de enquadramento + rosto
          float a = r, k = r * 0.34f;
          c.drawLine(cx - a, cy - a + k, cx - a, cy - a, p); c.drawLine(cx - a, cy - a, cx - a + k, cy - a, p);
          c.drawLine(cx + a - k, cy - a, cx + a, cy - a, p); c.drawLine(cx + a, cy - a, cx + a, cy - a + k, p);
          c.drawLine(cx - a, cy + a - k, cx - a, cy + a, p); c.drawLine(cx - a, cy + a, cx - a + k, cy + a, p);
          c.drawLine(cx + a - k, cy + a, cx + a, cy + a, p); c.drawLine(cx + a, cy + a, cx + a, cy + a - k, p);
          c.drawCircle(cx, cy - r * 0.18f, r * 0.30f, p);
          c.drawArc(new RectF(cx - r * 0.52f, cy + r * 0.22f, cx + r * 0.52f, cy + r * 0.95f), 180, 180, false, p);
          break;
        }
        default: break;
      }
      if (badge != null) {
        f.setColor(col); f.setTextSize(s * 0.42f);
        c.drawText(badge, cx + r + s * 0.28f, cy + s * 0.15f, f);
      }
    }
  }

  // =====================================================================
  /** Grade, guias de enquadramento, área segura, nível e quadradinho de foco. */
  public static class OverlayView extends View {
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), mask = new Paint(), fp = new Paint(Paint.ANTI_ALIAS_FLAG), lv = new Paint(Paint.ANTI_ALIAS_FLAG);
    public int grid = 1;
    public float guide = 0f;
    public float guideOpacity = 0.5f;
    public boolean safe = false, level = false;
    public float roll = 0f;
    public float videoAspect = 9f / 16f;
    float fx = -1, fy = -1; long fAt = 0;

    public OverlayView(Context c) {
      super(c);
      p.setColor(0x66FFFFFF); p.setStrokeWidth(dp(c, 1)); p.setStyle(Paint.Style.STROKE);
      fp.setColor(ACC); fp.setStyle(Paint.Style.STROKE); fp.setStrokeWidth(dp(c, 2));
      lv.setStrokeWidth(dp(c, 2)); lv.setStrokeCap(Paint.Cap.ROUND);
    }

    public void focusAt(float x, float y) { fx = x; fy = y; fAt = System.currentTimeMillis(); invalidate(); postDelayed(this::invalidate, 1000); }

    RectF videoRect() {
      float w = getWidth(), h = getHeight();
      float vw = w, vh = w / videoAspect;
      if (vh > h) { vh = h; vw = h * videoAspect; }
      return new RectF((w - vw) / 2, (h - vh) / 2, (w + vw) / 2, (h + vh) / 2);
    }

    @Override protected void onDraw(Canvas c) {
      RectF v = videoRect();
      float w = v.width(), h = v.height();
      p.setPathEffect(null); p.setColor(0x66FFFFFF);
      if (grid > 0) {
        for (int i = 1; i < 3; i++) {
          c.drawLine(v.left + w * i / 3f, v.top, v.left + w * i / 3f, v.bottom, p);
          c.drawLine(v.left, v.top + h * i / 3f, v.right, v.top + h * i / 3f, p);
        }
        if (grid == 2) {
          float k = dp(getContext(), 10);
          c.drawLine(v.centerX() - k, v.centerY(), v.centerX() + k, v.centerY(), p);
          c.drawLine(v.centerX(), v.centerY() - k, v.centerX(), v.centerY() + k, p);
        }
      }
      if (guide > 0) {
        float gw = w, gh = w / guide;
        if (gh > h) { gh = h; gw = h * guide; }
        RectF g = new RectF(v.centerX() - gw / 2, v.centerY() - gh / 2, v.centerX() + gw / 2, v.centerY() + gh / 2);
        mask.setColor(Color.argb((int) (guideOpacity * 255), 0, 0, 0));
        c.drawRect(v.left, v.top, v.right, g.top, mask);
        c.drawRect(v.left, g.bottom, v.right, v.bottom, mask);
        c.drawRect(v.left, g.top, g.left, g.bottom, mask);
        c.drawRect(g.right, g.top, v.right, g.bottom, mask);
        p.setColor(0xCCFFFFFF); c.drawRect(g, p);
      }
      if (safe) {
        p.setColor(0x88FFFFFF);
        p.setPathEffect(new DashPathEffect(new float[]{dp(getContext(), 6), dp(getContext(), 6)}, 0));
        c.drawRect(v.left + w * 0.05f, v.top + h * 0.05f, v.right - w * 0.05f, v.bottom - h * 0.05f, p);
        p.setPathEffect(null);
      }
      if (level) {
        boolean ok = Math.abs(roll) < 1f;
        lv.setColor(ok ? 0xFF3DDC84 : 0xDDFFFFFF);
        float len = Math.min(w, h) * 0.18f;
        double a = Math.toRadians(roll);
        float dx = (float) Math.cos(a) * len, dy = (float) Math.sin(a) * len;
        c.drawLine(v.centerX() - dx, v.centerY() - dy, v.centerX() + dx, v.centerY() + dy, lv);
        c.drawLine(v.centerX() - len * 1.25f, v.centerY(), v.centerX() - len * 1.1f, v.centerY(), lv);
        c.drawLine(v.centerX() + len * 1.1f, v.centerY(), v.centerX() + len * 1.25f, v.centerY(), lv);
      }
      if (fx >= 0 && System.currentTimeMillis() - fAt < 900) {
        float r = dp(getContext(), 36);
        c.drawRect(fx - r, fy - r, fx + r, fy + r, fp);
      }
    }
  }
}
