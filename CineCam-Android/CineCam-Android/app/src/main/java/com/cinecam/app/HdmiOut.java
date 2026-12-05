package com.cinecam.app;

import android.app.Presentation;
import android.content.Context;
import android.graphics.Color;
import android.hardware.display.DisplayManager;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Saída HDMI limpa: quando um monitor/TV/placa de captura é ligado pelo cabo USB-C → HDMI,
 * mostra só a imagem da câmera (sem botões), como a "Alimentação limpa" da Blackmagic.
 */
class HdmiOut implements DisplayManager.DisplayListener {
  final MainActivity a;
  DisplayManager dm;
  Presentation pres;
  Surface surf;
  int sw, sh;

  HdmiOut(MainActivity a) { this.a = a; }

  void start() {
    try {
      dm = (DisplayManager) a.getSystemService(Context.DISPLAY_SERVICE);
      dm.registerDisplayListener(this, a.ui);
    } catch (Throwable ignored) { }
    check();
  }

  void stop() {
    try { if (dm != null) dm.unregisterDisplayListener(this); } catch (Throwable ignored) { }
    dismiss();
  }

  void check() {
    if (dm == null) return;
    if (!a.pb("hdmi", true)) { dismiss(); return; }
    Display[] ds = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
    if (ds == null || ds.length == 0) { dismiss(); return; }
    Display d = ds[0];
    if (pres != null && pres.getDisplay() != null && pres.getDisplay().getDisplayId() == d.getDisplayId()) return;
    dismiss();
    show(d);
  }

  void show(Display d) {
    try {
      pres = new Presentation(a, d);
      FrameLayout fl = new FrameLayout(pres.getContext());
      fl.setBackgroundColor(Color.BLACK);
      SurfaceView sv = new SurfaceView(pres.getContext());
      fl.addView(sv, new FrameLayout.LayoutParams(-1, -1));
      sv.getHolder().addCallback(new SurfaceHolder.Callback() {
        @Override public void surfaceCreated(SurfaceHolder h) { }
        @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { detach(); surf = h.getSurface(); sw = w; sh = hh; attach(); }
        @Override public void surfaceDestroyed(SurfaceHolder h) { detach(); surf = null; }
      });
      pres.setContentView(fl);
      if (pres.getWindow() != null) pres.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
      pres.show();
      a.toast("HDMI conectado: saída limpa ligada.");
    } catch (Throwable e) {
      pres = null;
      a.toast("Não consegui abrir a saída HDMI: " + e.getMessage());
    }
  }

  void dismiss() {
    detach();
    surf = null;
    try { if (pres != null) pres.dismiss(); } catch (Throwable ignored) { }
    pres = null;
  }

  /** Liga a imagem da câmera na tela externa (API de pré-visualização múltipla do RootEncoder, via reflexão). */
  void attach() {
    if (surf == null || a.stream == null) return;
    try {
      Object gl = a.stream.getGlInterface();
      Class<?> cfgCls = Class.forName("com.pedro.library.view.preview.MultiPreviewConfig");
      Object cfg = null;
      for (Constructor<?> c : cfgCls.getConstructors()) {
        Class<?>[] t = c.getParameterTypes();
        if (t.length != 7) continue;   // construtor completo (sem o sintético do Kotlin)
        Object[] args = new Object[t.length];
        int ints = 0, bools = 0;
        for (int i = 0; i < t.length; i++) {
          if (t[i] == int.class) args[i] = ints++ == 0 ? sw : sh;
          else if (t[i] == boolean.class) { bools++; args[i] = bools == 3 ? a.vert() : false; }  // 3º boolean = isPortrait
          else if (t[i].isEnum()) {
            Object v = null;
            for (Object e : t[i].getEnumConstants()) if ("Adjust".equals(((Enum<?>) e).name())) v = e;
            args[i] = v != null ? v : t[i].getEnumConstants()[0];
          } else args[i] = null;
        }
        cfg = c.newInstance(args);
        break;
      }
      if (cfg == null) throw new Exception("sem configuração");
      Method m = gl.getClass().getMethod("addMultiPreviewSurface", Surface.class, cfgCls);
      m.invoke(gl, surf, cfg);
    } catch (Throwable e) {
      a.toast("Saída HDMI: não deu para ligar a imagem (" + e.getClass().getSimpleName() + ").");
    }
  }

  void detach() {
    if (surf == null || a.stream == null) return;
    try {
      Object gl = a.stream.getGlInterface();
      gl.getClass().getMethod("removeMultiPreviewSurface", Surface.class).invoke(gl, surf);
    } catch (Throwable ignored) { }
  }

  /** Depois que a câmera reinicia, liga de novo a imagem na TV. */
  void reattach() { if (surf != null) { detach(); attach(); } }

  @Override public void onDisplayAdded(int id) { check(); }
  @Override public void onDisplayRemoved(int id) { check(); }
  @Override public void onDisplayChanged(int id) { }
}
