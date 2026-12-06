package com.cinecam.app;

import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.params.Face;
import android.os.SystemClock;
import android.util.Range;

/**
 * Rastreamento de rosto com zoom automático (estilo "câmera que segue a pessoa").
 *
 * Usa o detector de rosto do próprio celular (Camera2, sem internet e sem biblioteca extra).
 * Quando ligado, o JDCamera aproxima até o rosto ficar no tamanho escolhido
 * (Rosto / Busto / Meio corpo / Corpo inteiro) e afasta sozinho quando a pessoa
 * chega perto da borda ou sai do quadro. Liga/desliga pelo botão de rosto no topo
 * (toque = liga/desliga, segurar = opções) ou pelo botão Volume − (se ativado em Configurações).
 */
class FaceTrack {
  final MainActivity a;
  boolean on = false;

  // capacidade da câmera atual
  int faceMode = CaptureRequest.STATISTICS_FACE_DETECT_MODE_OFF;
  Rect activeArray = null;

  // medidas do rosto (escritas pela thread da câmera)
  volatile float size = 0f, hx = 0f, hy = 0f, dx = 0f, dy = 0f;
  volatile long lastSeen = 0;
  float homeZoom = 1f;

  /** Tamanho do rosto (fração do lado menor da imagem) para cada enquadramento. */
  static final float[] FRAME_GOAL = {0.42f, 0.26f, 0.17f, 0.10f};
  static final String[] FRAME_NAMES = {"Rosto (bem perto)", "Busto", "Meio corpo", "Corpo inteiro"};
  static final float[] SPEED = {0.035f, 0.07f, 0.13f};
  static final String[] SPEED_NAMES = {"Suave (cinema)", "Normal", "Rápida"};

  FaceTrack(MainActivity a) { this.a = a; }

  /** Lê o que a câmera aberta suporta. Chamado sempre que a câmera/lente muda. */
  void readCaps(CameraCharacteristics c) {
    faceMode = CaptureRequest.STATISTICS_FACE_DETECT_MODE_OFF;
    activeArray = null;
    lastSeen = 0; size = 0f;
    try {
      activeArray = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
      int[] modes = c.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES);
      if (modes != null) for (int m : modes) {
        // SIMPLE já basta (retângulo + confiança) e é mais leve que FULL
        if (m == CaptureRequest.STATISTICS_FACE_DETECT_MODE_SIMPLE) { faceMode = m; break; }
        if (m == CaptureRequest.STATISTICS_FACE_DETECT_MODE_FULL) faceMode = m;
      }
    } catch (Throwable ignored) { }
    if (on && !supported()) {
      on = false;
      a.ui.removeCallbacks(loop);
      a.toast("Esta lente não tem detector de rosto. Rastreamento desligado.");
      a.updateFaceIcon();
    }
  }

  boolean supported() { return faceMode != CaptureRequest.STATISTICS_FACE_DETECT_MODE_OFF; }

  /** Modo pedido à câmera (vai dentro do pedido de captura do applyManual). */
  int requestMode() { return on ? faceMode : CaptureRequest.STATISTICS_FACE_DETECT_MODE_OFF; }

  void toggle() { if (on) stop(true); else start(); }

  void start() {
    if (a.cam == null) return;
    if (!supported()) { a.toast("Esta câmera/lente não oferece detector de rosto. Tente a câmera principal (1x) ou a frontal."); return; }
    if (a.zoomRange == null) { a.toast("Esta lente não permite zoom."); return; }
    on = true;
    lastSeen = 0; size = 0f;
    homeZoom = Math.max(a.zoomRange.getLower(), Math.min(a.zoom, 1f));
    a.applyManual();
    a.ui.removeCallbacks(loop);
    a.ui.postDelayed(loop, 200);
    a.toast("Rastreamento de rosto LIGADO · " + FRAME_NAMES[frame()]);
    a.updateFaceIcon();
  }

  void stop(boolean msg) {
    if (!on) return;
    on = false;
    a.ui.removeCallbacks(loop);
    a.applyManual();
    if (msg) a.toast("Rastreamento de rosto DESLIGADO");
    a.updateFaceIcon();
  }

  int frame() { return Math.max(0, Math.min(3, a.pi("ftframe", 1))); }
  float speed() { return SPEED[Math.max(0, Math.min(2, a.pi("ftspeed", 1)))]; }
  float maxZoom() { return a.pi("ftmax", 4); }

  /** Chamado pela thread da câmera a cada quadro. */
  void onResult(CaptureResult r) {
    if (!on) return;
    try {
      Face[] faces = r.get(CaptureResult.STATISTICS_FACES);
      if (faces == null || faces.length == 0) return;
      // Região visível no mesmo sistema de coordenadas dos rostos (vale para zoom por recorte e por zoomRatio)
      Rect vis = r.get(CaptureResult.SCALER_CROP_REGION);
      if (vis == null || vis.width() <= 0) vis = activeArray;
      if (vis == null || vis.width() <= 0) return;
      Face best = null; int bestArea = 0;
      for (Face f : faces) {
        if (f == null || f.getBounds() == null) continue;
        if (faceMode == CaptureRequest.STATISTICS_FACE_DETECT_MODE_SIMPLE || faceMode == CaptureRequest.STATISTICS_FACE_DETECT_MODE_FULL) {
          if (f.getScore() < 30) continue;   // ignora detecções duvidosas
        }
        Rect b = f.getBounds();
        int area = b.width() * b.height();
        if (area > bestArea) { bestArea = area; best = f; }   // segue o rosto maior (quem está mais perto)
      }
      if (best == null) return;
      Rect b = best.getBounds();
      float short_ = Math.min(vis.width(), vis.height());
      float s = Math.max(b.width(), b.height()) / short_;
      float nx = (b.exactCenterX() - vis.exactCenterX()) / (vis.width() / 2f);
      float ny = (b.exactCenterY() - vis.exactCenterY()) / (vis.height() / 2f);
      float nhx = b.width() / (float) vis.width();
      float nhy = b.height() / (float) vis.height();
      // suaviza o tremido da detecção
      float k = (SystemClock.uptimeMillis() - lastSeen > 700) ? 1f : 0.3f;
      size += (s - size) * k; dx += (nx - dx) * k; dy += (ny - dy) * k; hx += (nhx - hx) * k; hy += (nhy - hy) * k;
      lastSeen = SystemClock.uptimeMillis();
    } catch (Throwable ignored) { }
  }

  /** Laço de controle: ajusta o zoom ~15 vezes por segundo, sempre suave. */
  final Runnable loop = new Runnable() {
    @Override public void run() {
      if (!on || a.cam == null) return;
      try { step(); } catch (Throwable ignored) { }
      a.ui.postDelayed(this, 66);
    }
  };

  void step() {
    Range<Float> zr = a.zoomRange;
    if (zr == null) return;
    float lo = zr.getLower(), hi = Math.max(lo, Math.min(zr.getUpper(), maxZoom()));
    float z = a.zoom <= 0 ? 1f : a.zoom;
    long age = SystemClock.uptimeMillis() - lastSeen;
    float target;
    if (lastSeen > 0 && age < 700 && size > 0.005f) {
      float goal = FRAME_GOAL[frame()];
      float want = z * goal / size;
      // nunca deixa o rosto sair do quadro: se a pessoa vai para a borda, afasta
      float ex = Math.abs(dx) + hx, ey = Math.abs(dy) + hy;
      if (ex > 0.01f) want = Math.min(want, z * 0.85f / ex);
      if (ey > 0.01f) want = Math.min(want, z * 0.85f / ey);
      target = want;
      // zona morta: pequenas variações não mexem o zoom (evita "respirar")
      if (Math.abs(target - z) / z < 0.08f) target = z;
    } else if (age > 2500) {
      target = homeZoom;   // perdeu o rosto: abre o quadro para achar a pessoa de novo
    } else {
      target = z;          // perdeu por um instante: segura
    }
    target = Math.max(lo, Math.min(hi, target));
    float nz = (float) (z * Math.pow(target / z, speed()));
    if (Math.abs(nz - z) < 0.003f) return;
    a.zoom = nz;
    a.cam.setZoom(nz);
  }
}
