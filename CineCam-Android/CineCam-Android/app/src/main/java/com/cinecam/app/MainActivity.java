package com.cinecam.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.media.Image;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Range;
import android.util.Rational;
import android.util.Size;
import android.util.SizeF;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.pedro.common.ConnectChecker;
import com.pedro.common.VideoCodec;
import com.pedro.encoder.input.audio.CustomAudioEffect;
import com.pedro.encoder.input.gl.render.RenderMode;
import com.pedro.encoder.input.gl.render.filters.AssistFilterRender;
import com.pedro.encoder.input.gl.render.filters.CineFilterRender;
import com.pedro.encoder.input.gl.render.filters.OverlayFilterRender;
import com.pedro.encoder.input.sources.audio.MicrophoneSource;
import com.pedro.encoder.input.sources.video.Camera2Source;
import com.pedro.encoder.input.video.Camera2ApiManager;
import com.pedro.library.base.recording.RecordController;
import com.pedro.library.multiple.MultiStream;
import com.pedro.library.multiple.MultiType;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import kotlin.Unit;

public class MainActivity extends Activity implements SurfaceHolder.Callback, SensorEventListener {

  // ---------- cores ----------
  static final int ACC = Views.ACC, INK = Views.INK, DIM = Views.DIM, REC = 0xFFFF2D2D, OK = 0xFF3DDC84;
  static final int BAR = 0xF20B0F17, PANEL = 0xE60E131D, CARD = 0xFF161C28, CHIP = 0xFF1F2736, LINE = 0xFF232B3B;

  static final String[] LOOKS = {"Natural", "Cinema", "Filme quente", "Preto e branco", "Noite fria", "Log (flat)", "Vibrante", "Bleach", "Teal suave"};
  static final int[][] LOOK_SW = {{0xFF8A8F99, 0xFFD8DCE3}, {0xFF1F5E6E, 0xFFE89A4B}, {0xFF7A4A2A, 0xFFF2D39B}, {0xFF222222, 0xFFDDDDDD},
      {0xFF1A2A4A, 0xFF8FB3D9}, {0xFF6E6E6E, 0xFFB5B5B5}, {0xFFD62F5B, 0xFF2FB6D6}, {0xFF4A4A40, 0xFFC9C2A0}, {0xFF2B5F66, 0xFFD9B48F}};
  static final String[][] DESTS = {
      {"YouTube", "rtmp://a.rtmp.youtube.com/live2", "YouTube Studio → Criar → Transmitir ao vivo → copie só a Chave da transmissão (o servidor já está certo)."},
      {"Facebook", "rtmps://live-api-s.facebook.com:443/rtmp/", "Facebook → Vídeo ao vivo → Usar chave de transmissão."},
      {"Instagram", "", "No computador: instagram.com → Criar → Vídeo ao vivo. Copie URL e chave (muda a cada live)."},
      {"TikTok", "", "TikTok LIVE Center / Transmitir pelo PC. Só contas liberadas. A chave muda a cada live."},
      {"Kwai", "", "Só se o Kwai liberar servidor e chave RTMP para sua conta."},
      {"Outro (RTMP)", "", "Qualquer plataforma com URL do servidor e chave."}};
  static final int[] DEST_COLORS = {0xFFE62117, 0xFF1877F2, 0xFFC13584, 0xFF111111, 0xFFFF7E1B, 0xFF3A3F4B};
  static final String[] DEST_ICONS = {"▶", "f", "◎", "♪", "K", "⇪"};
  static final int[] WB_PRESET_K = {2850, 4000, 5500, 6500, 7500};
  static final int[] WB_PRESET_MODE = {CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT, CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT,
      CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT, CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT, CaptureRequest.CONTROL_AWB_MODE_SHADE};
  static final int REQ_PERM = 1, REQ_LUT = 2;

  // ---------- estado ----------
  SharedPreferences sp;
  MultiStream stream;
  Camera2Source cam;
  MicrophoneSource mic;
  CineFilterRender baseFilter, lookFilter;
  OverlayFilterRender sceneFilter;
  final LiveStudio studio = new LiveStudio(this);
  final QualityWatch quality = new QualityWatch(this);
  final HdmiOut hdmi = new HdmiOut(this);
  final FaceTrack face = new FaceTrack(this);
  AssistFilterRender assist;
  final Handler ui = new Handler(Looper.getMainLooper());
  boolean surfaceReady = false;

  Long shutterNs = null; Integer iso = null; int ev = 0; Integer wbK = null; int tint = 0; Float focus = null; float zoom = 1f;
  boolean aeLock = false, awbLock = false, torch = false;
  volatile Long lastExp = null; volatile Integer lastIso = null; volatile Float lastFocus = null;
  volatile long refExp = 0; volatile int refIso = 0; volatile long lastResultMs = 0;
  Range<Long> expRange; Range<Integer> isoRange; Range<Integer> evRange; Rational evStep; float minFocus = 0f;
  Range<Float> zoomRange; boolean manualSensor = false; float fNumber = 0f; float focalEq = 0f;
  List<Range<Integer>> fpsRanges = new ArrayList<>();
  final ArrayList<String[]> lenses = new ArrayList<>();

  boolean recording = false; long recStart = 0; String recPath;
  final boolean[] destActive = new boolean[DESTS.length];
  final String[] destState = new String[DESTS.length];
  long liveStart = 0; volatile long liveBitrate = 0; boolean liveForceH264 = false;
  float roll = 0f, downX = 0f; boolean dimmed = false;
  long lastHist = 0, lastMeter = 0;

  // ---------- views ----------
  FrameLayout root, pageCamera, panelHolder;
  View pageMedia, pageLive, pageSettings;
  LinearLayout mediaGrid, liveBody, settingsList, navBar;
  SurfaceView surface; View topBar;

  /** Vertical ligado = imagem 9:16 em tela cheia. Desligado = quadro 16:9 horizontal no topo, como na Blackmagic. */
  void applyPreviewLayout() {
    if (surface == null || overlay == null) return;
    FrameLayout.LayoutParams lp;
    // vertical = app em pé (9:16); horizontal = app deitado (16:9), imagem em tela cheia nos dois
    lp = new FrameLayout.LayoutParams(-1, -1);
    surface.setLayoutParams(lp);
    overlay.setLayoutParams(new FrameLayout.LayoutParams(lp));
    if (pageCamera != null) pageCamera.setBackgroundColor(Color.BLACK);
  }
  /**
   * Vertical ligado: app e vídeo em pé (9:16) para Instagram/TikTok/Kwai.
   * Vertical desligado: o app deita e o vídeo/live sai na horizontal (16:9) para o YouTube.
   * A orientação do vídeo fica travada (não depende do sensor), então não vira sozinha.
   */
  void applyOrientation() {
    boolean v = vert();
    int want = v ? ActivityInfo.SCREEN_ORIENTATION_PORTRAIT : ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
    if (getRequestedOrientation() != want) setRequestedOrientation(want);
    if (stream == null) return;
    // A biblioteca acerta sozinha a rotação da imagem pelo sensor (como antes, quando o vertical funcionava certo).
    // A tela fica travada em pé (vertical) ou deitada (horizontal), então a imagem sai sempre na orientação escolhida.
    try { stream.getGlInterface().setAutoHandleOrientation(true); } catch (Throwable ignored) { }
    // pré-visualização sem esticar: mantém a proporção real do vídeo (faixas pretas se a tela for mais comprida)
    try {
      Object gl = stream.getGlInterface();
      for (java.lang.reflect.Method m : gl.getClass().getMethods()) {
        if (!m.getName().equals("setAspectRatioMode") || m.getParameterTypes().length != 1 || !m.getParameterTypes()[0].isEnum()) continue;
        for (Object e : m.getParameterTypes()[0].getEnumConstants())
          if (((Enum<?>) e).name().equalsIgnoreCase("Adjust")) m.invoke(gl, e);
      }
    } catch (Throwable ignored) { }
  }
  Views.OverlayView overlay;
  Views.HistogramView hist;
  Views.MeterView meter;
  TextView tFormat, tTime, tLive, tStatus;
  LinearLayout paramRow;
  Views.IconView iFocus, iLut, iLens, iEv, iAe, iGuides, iTorch, iFace;
  TextView bRec;
  String openPanel = null;
  int page = 0;

  // =====================================================================
  @Override
  protected void onCreate(Bundle b) {
    super.onCreate(b);
    requestWindowFeature(Window.FEATURE_NO_TITLE);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    getWindow().setStatusBarColor(Color.BLACK);
    getWindow().setNavigationBarColor(Color.BLACK);
    setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    sp = getSharedPreferences("jd", MODE_PRIVATE);
    Arrays.fill(destState, "");
    buildUi();
    if (hasPerms()) init();
    else requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, REQ_PERM);
    ui.post(ticker);
  }

  // preferências
  int pi(String k, int d) { return sp.getInt(k, d); }
  boolean pb(String k, boolean d) { return sp.getBoolean(k, d); }
  String ps(String k, String d) { return sp.getString(k, d); }
  float pf(String k, float d) { return sp.getFloat(k, d); }
  void put(String k, Object v) {
    SharedPreferences.Editor e = sp.edit();
    if (v instanceof Integer) e.putInt(k, (Integer) v);
    else if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
    else if (v instanceof Float) e.putFloat(k, (Float) v);
    else e.putString(k, String.valueOf(v));
    e.apply();
  }

  int res() { return pi("res", 1080); }
  int fps() { return pi("fps", 30); }
  boolean vert() { return pb("vert", true); }
  int bitrate() {
    int q = pi("q", 1), r = res();
    int[] t = r == 2160 ? new int[]{80, 60, 45, 30} : r == 720 ? new int[]{20, 12, 8, 5} : new int[]{40, 24, 16, 10};
    int v = t[Math.max(0, Math.min(3, q))];
    if (fps() >= 50) v = v * 3 / 2;
    if (r == 2160) v = Math.min(v, 100);   // acima disso o codificador do celular começa a perder quadros
    return v * 1_000_000;
  }
  /** Taxa da live: "Auto" escolhe pela resolução e fps (recomendações do YouTube); ou o valor fixo escolhido. */
  int liveBitrateBps() {
    int v = pi("livebr", 0);
    if (v <= 0) {
      int h = pi("liveres", 1080);
      v = h <= 720 ? 4 : h <= 1080 ? 8 : h <= 1440 ? 14 : 25;
      if (fps() >= 50) v = v * 3 / 2;
    }
    return v * 1_000_000;
  }

  boolean hasPerms() {
    return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
  }

  @Override
  public void onRequestPermissionsResult(int code, String[] p, int[] r) {
    super.onRequestPermissionsResult(code, p, r);
    if (code == REQ_PERM) {
      if (hasPerms()) init();
      else { tStatus.setText("O JDCamera precisa da câmera e do microfone. Libere em Configurações do Android → Apps → JDCamera."); tStatus.setVisibility(View.VISIBLE); }
    }
  }

  // =====================================================================
  // CÂMERA
  // =====================================================================
  void init() {
    if (stream != null) return;
    ConnectChecker[] checkers = new ConnectChecker[DESTS.length];
    for (int i = 0; i < DESTS.length; i++) checkers[i] = new DestChecker(i);
    stream = new MultiStream(this, checkers, null, null, null);
    cam = (Camera2Source) stream.getVideoSource();
    studio.resetToCamera();   // ao abrir o app, sempre começa na cena "Câmera" (capa esconde a câmera)
    try { mic = (MicrophoneSource) stream.getAudioSource(); } catch (Throwable e) { mic = null; }
    applyOrientation();
    for (int i = 0; i < DESTS.length; i++) {
      try { stream.getStreamClient(MultiType.RTMP, i).setReTries(10); } catch (Throwable ignored) { }
    }
    try {
      cam.setCustomOnCaptureCompletedCallback((session, request, result) -> {
        Long e = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
        Integer s = result.get(CaptureResult.SENSOR_SENSITIVITY);
        Float f = result.get(CaptureResult.LENS_FOCUS_DISTANCE);
        if (e != null) lastExp = e;
        if (s != null) lastIso = s;
        if (f != null) lastFocus = f;
        lastResultMs = SystemClock.uptimeMillis();
        Integer aem = request.get(CaptureRequest.CONTROL_AE_MODE);
        if (e != null && s != null && (aem == null || aem != CaptureRequest.CONTROL_AE_MODE_OFF)) { refExp = e; refIso = s; }
        face.onResult(result);
        return Unit.INSTANCE;
      });
    } catch (Throwable ignored) { }
    if (mic != null) {
      try {
        mic.setAudioEffect(new CustomAudioEffect() {
          @Override public byte[] process(byte[] pcm) { pcm = studio.mixAudio(pcm); measureAudio(pcm); return pcm; }
        });
      } catch (Throwable ignored) { }
    }
    prepare();
    if (surfaceReady) startPreview();
  }

  int[] size() {
    int h = res();
    // na live vale a "Resolução da live" (padrão 1080p Full HD; 1440p e 4K para YouTube)
    if (liveForceH264 || isLive()) h = pi("liveres", 1080);
    int w = h == 720 ? 1280 : h == 1440 ? 2560 : h == 2160 ? 3840 : 1920;
    // lente que não entrega essa resolução (ex.: frontal sem 4K): usa a maior 16:9 que ela entrega, sem esticar
    if (camSize != null && camSize[1] < h) return camSize.clone();
    return new int[]{w, h};
  }

  /** Resolução forçada para a lente atual (null = a escolhida em Configurações). */
  int[] camSize = null;
  int sizeFixes = 0;

  /**
   * Corrige imagem esticada: se a lente aberta (ex.: câmera frontal) não entrega exatamente a resolução do vídeo,
   * a câmera manda 4:3 e a imagem é esticada para 16:9. Aqui o app escolhe a maior resolução 16:9 que essa lente
   * entrega de verdade e reabre a câmera nela. Ao voltar para a traseira, volta a resolução normal (ex.: 4K).
   */
  void checkCameraSize() {
    if (cam == null || stream == null) return;
    try {
      String id = String.valueOf(cam.getCurrentCameraId());
      CameraManager m = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
      android.hardware.camera2.params.StreamConfigurationMap map =
          m.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
      if (map == null) return;
      Size[] outs = map.getOutputSizes(android.graphics.SurfaceTexture.class);
      if (outs == null || outs.length == 0) return;
      int[] saved = camSize; camSize = null;
      int[] want = size(); camSize = saved;               // resolução normal, sem correção
      int[] best = null; boolean exact = false;
      for (Size o : outs) {
        int w = Math.max(o.getWidth(), o.getHeight()), h = Math.min(o.getWidth(), o.getHeight());
        if (w == want[0] && h == want[1]) exact = true;     // a lente entrega exatamente: não precisa corrigir
        if (w * 9 != h * 16 || h > want[1] || h < 480 || (w & 1) == 1 || (h & 1) == 1) continue;
        if (best == null || h > best[1]) best = new int[]{w, h};
      }
      int[] next = exact ? null : best;
      if (java.util.Arrays.equals(next, camSize)) return;  // já está certo
      if (stream.isRecording() || isLive()) {
        if (next != null) toast("Esta câmera não entrega " + want[1] + "p e a imagem pode esticar. Troque de câmera antes de gravar/entrar ao vivo.");
        return;
      }
      if (++sizeFixes > 3) return;                        // segurança: nunca fica reiniciando sem parar
      camSize = next;
      if (next != null) toast("Esta câmera não entrega " + (want[1] == 2160 ? "4K" : want[1] + "p") + " para outros apps: usando "
          + (next[1] == 2160 ? "4K" : next[1] + "p") + " sem esticar.");
      final String keep = id;
      restartCamera();
      // depois de reiniciar, reabre a mesma lente (frontal) já na resolução certa
      ui.postDelayed(() -> {
        try { if (!keep.equals(String.valueOf(cam.getCurrentCameraId()))) cam.openCameraId(keep); } catch (Throwable ignored) { }
      }, 600);
      ui.postDelayed(() -> sizeFixes = 0, 6000);
    } catch (Throwable ignored) { }
  }

  void prepare() {
    int[] s = size();
    try {
      boolean h265 = "h265".equals(ps("codec", "h264")) && !liveForceH264;
      stream.setVideoCodec(h265 ? VideoCodec.H265 : VideoCodec.H264);
    } catch (Throwable ignored) { }
    boolean ok = tryPrepare(s[0], s[1], fps());
    if (!ok && fps() > 30) {
      toast("Este celular não aceitou " + fps() + " fps em " + res() + "p. Usando 30 fps.");
      put("fps", 30); ok = tryPrepare(s[0], s[1], 30);
    }
    if (!ok && (liveForceH264 || isLive()) && pi("liveres", 1080) > 1080) {
      toast("Este celular não aceitou essa resolução na live. Usando 1080p.");
      put("liveres", 1080); s = size(); ok = tryPrepare(s[0], s[1], fps());
    }
    if (!ok && res() > 1080 && !(liveForceH264 || isLive())) {
      toast("4K não suportado aqui. Usando 1080p.");
      put("res", 1080); s = size(); ok = tryPrepare(s[0], s[1], fps());
    }
    if (!ok) toast("Não consegui configurar a câmera/microfone.");
    try {
      int max = cam.getMaxSupportedFps(new Size(s[0], s[1]));
      if (max > 0 && max < fps()) toast("Nesta lente a câmera chega a " + max + " fps em " + res() + "p.");
    } catch (Throwable ignored) { }
    if (mic != null) { try { mic.setMicrophoneVolume(pf("gain", 1f)); } catch (Throwable ignored) { } }
    if (!pb("audio", true) && mic != null) { try { mic.mute(); } catch (Throwable ignored) { } }
    if (mic != null) {
      try {
        mic.setAudioEffect(new CustomAudioEffect() {
          @Override public byte[] process(byte[] pcm) { pcm = studio.mixAudio(pcm); measureAudio(pcm); return pcm; }
        });
      } catch (Throwable ignored) { }
    }
    applyOrientation();
    if (surface != null) surface.post(this::applyPreviewLayout);
    overlay.videoAspect = vert() ? (float) s[1] / s[0] : (float) s[0] / s[1];
    overlay.invalidate();
    updateTop();
  }

  boolean tryPrepare(int w, int h, int f) {
    try {
      int br = isLive() || liveForceH264 ? liveBitrateBps() : bitrate();
      return stream.prepareVideo(w, h, br, f, 1, vert() ? 90 : 0)
          && stream.prepareAudio(pi("sr", 48000), pb("stereo", true), 192_000, false, pb("anr", false));
    } catch (Throwable e) {
      return false;
    }
  }

  /** Depois de girar a tela o tamanho da pré-visualização muda: avisa o desenho, senão a imagem fica fora da tela (tela preta). */
  void fixPreviewSize() {
    if (stream == null || surface == null || surface.getWidth() <= 0) return;
    try { stream.getGlInterface().setPreviewResolution(surface.getWidth(), surface.getHeight()); } catch (Throwable ignored) { }
  }

  @Override public void onConfigurationChanged(android.content.res.Configuration c) {
    super.onConfigurationChanged(c);
    ui.postDelayed(() -> { applyLandscapeLayout(); applyPreviewLayout(); fixPreviewSize(); }, 150);
    ui.postDelayed(this::fixPreviewSize, 800);
  }

  void startPreview() {
    if (stream == null || stream.isOnPreview()) return;
    try {
      stream.startPreview(surface);
      setupFilters();
      ui.postDelayed(this::fixPreviewSize, 250);
      ui.postDelayed(this::fixPreviewSize, 1200);
    } catch (Throwable e) {
      toast("Erro ao abrir a câmera: " + e.getMessage());
    }
    ui.postDelayed(this::afterCameraOpen, 900);
    ui.postDelayed(this::startAudioMonitor, 1200);
  }

  void setupFilters() {
    baseFilter = new CineFilterRender();
    lookFilter = new CineFilterRender();
    assist = new AssistFilterRender();
    sceneFilter = new OverlayFilterRender();
    try { lookFilter.setRenderMode(pb("lutrec", true) ? RenderMode.ALL : RenderMode.PREVIEW); } catch (Throwable ignored) { }
    try { assist.setRenderMode(RenderMode.PREVIEW); } catch (Throwable ignored) { }
    applyBase(); applyLook(false); applyAssist();
    try {
      stream.getGlInterface().clearFilters();
      stream.getGlInterface().addFilter(baseFilter);
      stream.getGlInterface().addFilter(lookFilter);
      stream.getGlInterface().addFilter(sceneFilter);
      stream.getGlInterface().addFilter(assist);
    } catch (Throwable e) {
      try { stream.getGlInterface().setFilter(lookFilter); } catch (Throwable ignored) { }
    }
    applyOrientation();
    studio.attach(sceneFilter);
    ui.postDelayed(hdmi::reattach, 800);
  }

  void afterCameraOpen() {
    readCharacteristics();
    updateTop();
    ui.postDelayed(this::checkCameraSize, 300);
    if (zoomRange != null && zoom > 1f) { try { cam.setZoom(zoom); } catch (Throwable ignored) { } }
    startHistogram();
    quality.start();
    applyManual();
    ui.postDelayed(this::apply180, 1500);
    updateParams();
  }

  void restartCamera() {
    if (stream == null) return;
    if (stream.isRecording()) { toast("Pare a gravação antes de mudar isso."); return; }
    try { if (stream.isOnPreview()) stream.stopPreview(); stream.release(); } catch (Throwable ignored) { }
    prepare();
    if (surfaceReady) startPreview();
  }

  void readCharacteristics() {
    try {
      CameraManager m = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
      String id = String.valueOf(cam.getCurrentCameraId());
      CameraCharacteristics c = m.getCameraCharacteristics(id);
      expRange = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
      isoRange = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
      evRange = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
      evStep = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP);
      Float mf = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
      minFocus = mf == null ? 0f : mf;
      float[] ap = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES);
      fNumber = ap != null && ap.length > 0 ? ap[0] : 0f;
      focalEq = equivFocal(c);
      Range<Integer>[] fr = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
      fpsRanges = fr == null ? new ArrayList<>() : Arrays.asList(fr);
      int[] caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
      face.readCaps(c);
      manualSensor = false;
      if (caps != null) for (int x : caps) if (x == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) manualSensor = true;
      buildLensList(m);
    } catch (Throwable e) {
      manualSensor = false;
    }
    try { zoomRange = cam.getZoomRange(); } catch (Throwable e) { zoomRange = null; }
  }

  static float equivFocal(CameraCharacteristics c) {
    try {
      float[] fl = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
      SizeF ss = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
      if (fl == null || fl.length == 0 || ss == null) return 0f;
      double diag = Math.sqrt(ss.getWidth() * ss.getWidth() + ss.getHeight() * ss.getHeight());
      return (float) (fl[0] * 43.27 / diag);
    } catch (Throwable e) { return 0f; }
  }

  void buildLensList(CameraManager m) {
    lenses.clear();
    try {
      // Todas as câmeras: as da lista oficial + as "escondidas" que a Samsung expõe (S23 Ultra: ultra-wide, tele 3x, tele 10x).
      java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>();
      try { for (String id : cam.camerasAvailable()) all.add(id); } catch (Throwable ignored) { }
      try { for (String id : m.getCameraIdList()) all.add(id); } catch (Throwable ignored) { }
      for (int i = 0; i < 64; i++) {
        String id = String.valueOf(i);
        if (all.contains(id)) continue;
        try { if (m.getCameraCharacteristics(id) != null) all.add(id); } catch (Throwable ignored) { }
      }
      java.util.HashSet<String> seen = new java.util.HashSet<>();
      int front = 0;
      for (String id : all) {
        CameraCharacteristics c;
        try { c = m.getCameraCharacteristics(id); } catch (Throwable e) { continue; }
        Integer facing = c.get(CameraCharacteristics.LENS_FACING);
        if (facing != null && facing == CameraCharacteristics.LENS_FACING_EXTERNAL) continue;
        float eq = equivFocal(c);
        String key = facing + ":" + Math.round(eq / 2f);
        if (!seen.add(key)) continue;
        String label;
        if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) label = "Frontal" + (++front > 1 ? " " + front : "");
        else label = eq > 0 ? Math.round(eq) + "mm" : "Câmera " + id;
        lenses.add(new String[]{id, label, String.valueOf(eq)});
      }
      // ordena: traseiras da mais aberta para a mais fechada, frontais no fim
      java.util.Collections.sort(lenses, (a, b) -> {
        boolean fa = a[1].startsWith("Frontal"), fb = b[1].startsWith("Frontal");
        if (fa != fb) return fa ? 1 : -1;
        return Float.compare(Float.parseFloat(a[2]), Float.parseFloat(b[2]));
      });
    } catch (Throwable ignored) { }
  }

  /** Aplica todos os ajustes manuais e de qualidade na câmera. */
  void applyManual() {
    if (cam == null) return;
    final Long sh = shutterNs; final Integer is = iso; final Float fo = focus; final Integer wk = wbK; final int ai = autoIso;
    final int e = ev, f = fps();
    final boolean manual = manualSensor && (sh != null || is != null);
    final long frame = 1_000_000_000L / Math.max(1, f);
    final boolean lockAe = aeLock, lockAwb = awbLock || (recording && pb("wblock", true));
    final int nr = pi("nr", 2), edge = pi("edge", 1), stab = pi("stab", 2), flick = pi("flicker", 0);
    final boolean dist = pb("distort", true);
    final int faceDetect = face.requestMode();
    Range<Integer> fixed = null;
    for (Range<Integer> r : fpsRanges) if (r.getUpper() == f && (fixed == null || r.getLower() > fixed.getLower())) fixed = r;
    final Range<Integer> fpsRange = fixed;
    final boolean hiFps = f >= 50;
    try {
      cam.setCustomRequest(bld -> {
        if (manual) {
          // Exposição de referência medida pelo automático: o valor que fica em "A" compensa o manual.
          long rE = refExp > 0 ? refExp : (lastExp != null ? lastExp : frame / 2);
          int rI = refIso > 0 ? refIso : (lastIso != null ? lastIso : 400);
          double evMul = Math.pow(2, e * (evStep != null ? evStep.doubleValue() : 1.0 / 3));
          double target = (double) rE * rI * evMul;
          long maxExp = frame; if (expRange != null) maxExp = Math.min(maxExp, expRange.getUpper());
          long minExp = expRange != null ? expRange.getLower() : 10_000L;
          int minIso = isoRange != null ? isoRange.getLower() : 50, maxIso = isoRange != null ? isoRange.getUpper() : 3200;
          long exp; int sens;
          if (sh != null) exp = Math.max(minExp, Math.min(maxExp, sh));
          else exp = Math.max(minExp, Math.min(maxExp, (long) (target / Math.max(1, is))));
          if (is != null) sens = Math.max(minIso, Math.min(maxIso, is));
          else if (ai > 0 && sh != null) sens = Math.max(minIso, Math.min(maxIso, ai));
          else sens = (int) Math.max(minIso, Math.min(maxIso, Math.round(target / Math.max(1L, exp))));
          bld.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF);
          bld.set(CaptureRequest.SENSOR_EXPOSURE_TIME, exp);
          bld.set(CaptureRequest.SENSOR_SENSITIVITY, sens);
          bld.set(CaptureRequest.SENSOR_FRAME_DURATION, frame);
        } else {
          bld.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
          bld.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, e);
          bld.set(CaptureRequest.CONTROL_AE_LOCK, lockAe);
          if (fpsRange != null) bld.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange);
        }
        if (wk == null) bld.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO);
        else bld.set(CaptureRequest.CONTROL_AWB_MODE, WB_PRESET_MODE[nearestPreset(wk)]);
        bld.set(CaptureRequest.CONTROL_AWB_LOCK, lockAwb && wk == null);
        if (fo != null) {
          bld.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
          bld.set(CaptureRequest.LENS_FOCUS_DISTANCE, fo);
        } else {
          bld.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
        }
        // Modos "alta qualidade" do Android podem baixar a taxa de quadros: a 50/60 fps usa os modos rápidos (sem perder fps).
        bld.set(CaptureRequest.CONTROL_CAPTURE_INTENT, CaptureRequest.CONTROL_CAPTURE_INTENT_VIDEO_RECORD);
        if (fpsRange != null) bld.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange);
        bld.set(CaptureRequest.NOISE_REDUCTION_MODE, nr == 2 && !hiFps ? CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY
            : nr >= 1 ? CaptureRequest.NOISE_REDUCTION_MODE_FAST : CaptureRequest.NOISE_REDUCTION_MODE_OFF);
        bld.set(CaptureRequest.EDGE_MODE, edge == 2 && !hiFps ? CaptureRequest.EDGE_MODE_HIGH_QUALITY
            : edge >= 1 ? CaptureRequest.EDGE_MODE_FAST : CaptureRequest.EDGE_MODE_OFF);
        bld.set(CaptureRequest.TONEMAP_MODE, hiFps ? CaptureRequest.TONEMAP_MODE_FAST : CaptureRequest.TONEMAP_MODE_HIGH_QUALITY);
        bld.set(CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE, hiFps ? CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_FAST : CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY);
        bld.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, stab >= 1 ? CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
            : CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF);
        bld.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, stab >= 2 ? CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
            : CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF);
        if (Build.VERSION.SDK_INT >= 28) {
          bld.set(CaptureRequest.DISTORTION_CORRECTION_MODE, dist ? (hiFps ? CaptureRequest.DISTORTION_CORRECTION_MODE_FAST : CaptureRequest.DISTORTION_CORRECTION_MODE_HIGH_QUALITY)
              : CaptureRequest.DISTORTION_CORRECTION_MODE_OFF);
        }
        bld.set(CaptureRequest.CONTROL_AE_ANTIBANDING_MODE, flick == 1 ? CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_50HZ
            : flick == 2 ? CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_60HZ
            : flick == 3 ? CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_OFF : CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_AUTO);
        // detector de rosto do próprio celular (só fica ligado com o rastreamento ativo)
        bld.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, faceDetect);
        return Unit.INSTANCE;
      });
    } catch (Throwable ex) {
      toast("O celular recusou esse ajuste.");
    }
    applyBase();
  }

  static int nearestPreset(int k) {
    int best = 0; double bd = 1e9;
    for (int i = 0; i < WB_PRESET_K.length; i++) {
      double d = Math.abs(1e6 / k - 1e6 / WB_PRESET_K[i]);
      if (d < bd) { bd = d; best = i; }
    }
    return best;
  }

  static float[] kelvinRgb(double k) {
    double t = k / 100.0, r, g, b;
    if (t <= 66) { r = 255; g = 99.4708025861 * Math.log(t) - 161.1195681661; }
    else { r = 329.698727446 * Math.pow(t - 60, -0.1332047592); g = 288.1221695283 * Math.pow(t - 60, -0.0755148492); }
    if (t >= 66) b = 255; else if (t <= 19) b = 0; else b = 138.5177312231 * Math.log(t - 10) - 305.0447927307;
    return new float[]{(float) Math.max(1, Math.min(255, r)), (float) Math.max(1, Math.min(255, g)), (float) Math.max(1, Math.min(255, b))};
  }

  /** Ajustes que vão para a imagem gravada: balanço fino, tom, perfil e desfoque de fundo. */
  void applyBase() {
    if (baseFilter == null) return;
    baseFilter.setTint(tint / 10f);
    baseFilter.setProfile(pi("profile", 0));
    baseFilter.setColorSpace(pi("cspace", 0));
    baseFilter.setBlur(pf("blur", 0f));
    baseFilter.setBlurQuality(fps() >= 50 || res() >= 2160 ? 20 : 48);
    baseFilter.setFocusRadius(pf("blurRadius", 0.2f));
    baseFilter.setLook(0);
    baseFilter.setAmount(1f);
    if (wbK != null) {
      float[] base = kelvinRgb(WB_PRESET_K[nearestPreset(wbK)]), tgt = kelvinRgb(wbK);
      float mr = (base[0] / tgt[0]) / (base[1] / tgt[1]), mb = (base[2] / tgt[2]) / (base[1] / tgt[1]);
      baseFilter.setWhiteBalance(mr, 1f, mb);
    } else baseFilter.setWhiteBalance(1f, 1f, 1f);
  }

  void applyAssist() {
    if (assist == null) return;
    assist.setZebra(pb("zebra", false), pi("zl", 95) / 100f);
    int pc = pi("pc", 0);
    float[][] cols = {{1f, .15f, .15f}, {.2f, 1f, .3f}, {.25f, .6f, 1f}, {1f, 1f, 1f}, {1f, .9f, .1f}};
    float[] c = cols[Math.max(0, Math.min(4, pc))];
    assist.setPeaking(pb("peak", false), c[0], c[1], c[2]);
    assist.setFalseColor(pb("falsecolor", false));
  }

  // ---------- histograma ----------
  // Histograma e medição de luz lidos do preview (PixelCopy), sem abrir um segundo fluxo na câmera:
  // um fluxo extra em YUV derrubava a câmera para ~30 fps e o vídeo a 60 fps travava.
  volatile boolean histRun = false; android.os.HandlerThread histThread; android.os.Handler histH; Bitmap histBmp;
  final Runnable histTick = this::histStep;
  int autoIso = 0;

  void startHistogram() {
    if (histRun) return;
    histRun = true;
    if (histThread == null) { histThread = new android.os.HandlerThread("jd-hist"); histThread.start(); histH = new android.os.Handler(histThread.getLooper()); }
    ui.removeCallbacks(histTick);
    ui.post(histTick);
  }

  void stopHistogram() { histRun = false; ui.removeCallbacks(histTick); }

  void histStep() {
    if (!histRun) return;
    try {
      if (surface != null && surfaceReady && surface.getWidth() > 0 && surface.getHolder().getSurface().isValid()) {
        if (histBmp == null) histBmp = Bitmap.createBitmap(72, 128, Bitmap.Config.ARGB_8888);
        final Bitmap b = histBmp;
        android.view.PixelCopy.request(surface, b, res -> { if (res == android.view.PixelCopy.SUCCESS) analyzeFrame(b); }, histH);
      }
    } catch (Throwable ignored) { }
    ui.postDelayed(histTick, fps() >= 50 ? 400 : 250);
  }

  void analyzeFrame(Bitmap b) {
    int w = b.getWidth(), h = b.getHeight();
    int[] px = new int[w * h];
    b.getPixels(px, 0, w, 0, 0, w, h);
    int[][] d = new int[3][64];
    double sum = 0, wsum = 0;
    for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) {
      int c = px[j * w + i];
      int R = (c >> 16) & 0xFF, G = (c >> 8) & 0xFF, B = c & 0xFF;
      d[0][R >> 2]++; d[1][G >> 2]++; d[2][B >> 2]++;
      double dx = (i - w / 2.0) / w, dy = (j - h / 2.0) / h;
      double wt = 1.0 - Math.min(0.8, (dx * dx + dy * dy) * 2.5);   // mede com peso no centro
      sum += (0.2126 * R + 0.7152 * G + 0.0722 * B) / 255.0 * wt; wsum += wt;
    }
    if (pb("hist", true)) hist.setData(d);
    final double mean = sum / Math.max(1e-6, wsum);
    ui.post(() -> autoIsoStep(mean));
  }

  /** Prioridade de obturador: obturador fixo (ex. 1/120 a 60 fps) e o ISO se ajusta sozinho à luz, como na Blackmagic. */
  void autoIsoStep(double mean) {
    if (!manualSensor || shutterNs == null || iso != null || aeLock || isoRange == null) return;
    if (pb("falsecolor", false) || pb("zebra", false)) return;
    double target = 0.42 * Math.pow(2, ev * (evStep != null ? evStep.doubleValue() : 1.0 / 3) * 0.5);
    double ratio = target / Math.max(0.02, mean);
    if (Math.abs(Math.log(ratio) / Math.log(2)) < 0.22) return;
    double step = Math.max(0.6, Math.min(1.7, Math.pow(ratio, 0.6)));
    int base = autoIso > 0 ? autoIso : (lastIso != null ? lastIso : 400);
    int next = (int) Math.max(isoRange.getLower(), Math.min(isoRange.getUpper(), Math.round(base * step)));
    if (Math.abs(next - base) < Math.max(4, base / 12)) return;
    autoIso = next;
    applyManual();
  }

  /** Obturador em 180° (1/2×fps): movimento natural, sem o efeito "travado" de obturador muito rápido a 60 fps. */
  void apply180() {
    if (!manualSensor || !pb("sh180", true) || shutterNs != null || iso != null) return;
    shutterNs = 1_000_000_000L / (2L * fps());
    autoIso = 0;
    applyManual(); updateParams();
  }

  void computeHistogram(Image img) {
    long now = SystemClock.uptimeMillis();
    if (now - lastHist < 160) return;
    lastHist = now;
    try {
      Image.Plane[] pl = img.getPlanes();
      ByteBuffer y = pl[0].getBuffer(), u = pl[1].getBuffer(), v = pl[2].getBuffer();
      int w = img.getWidth(), h = img.getHeight();
      int ys = pl[0].getRowStride(), us = pl[1].getRowStride(), up = pl[1].getPixelStride();
      int[][] d = new int[3][64];
      int step = Math.max(4, w / 160);
      for (int j = 0; j < h; j += step) {
        for (int i = 0; i < w; i += step) {
          int Y = y.get(j * ys + i) & 0xFF;
          int ci = (j / 2) * us + (i / 2) * up;
          int U = (u.get(ci) & 0xFF) - 128, V = (v.get(ci) & 0xFF) - 128;
          int R = clamp255(Y + 1.5748f * V), G = clamp255(Y - 0.1873f * U - 0.4681f * V), B = clamp255(Y + 1.8556f * U);
          d[0][R >> 2]++; d[1][G >> 2]++; d[2][B >> 2]++;
        }
      }
      hist.setData(d);
    } catch (Throwable ignored) { }
  }

  static int clamp255(float v) { return (int) Math.max(0, Math.min(255, v)); }

  // ---------- áudio ----------
  // Monitor do microfone para os medidores quando não está gravando nem ao vivo
  // (o microfone do encoder só liga ao gravar/transmitir).
  volatile boolean monRun = false; Thread monThread;

  void startAudioMonitor() {
    if (monRun || stream == null || !hasPerms() || !pb("audio", true)) return;
    if (stream.isRecording() || isLive()) return;
    monRun = true;
    final boolean st = pb("stereo", true);
    final float gainDb = (float) (20 * Math.log10(Math.max(0.05f, pf("gain", 1f))));
    monThread = new Thread(() -> {
      android.media.AudioRecord ar = null;
      try {
        int sr = 48000;
        int ch = st ? android.media.AudioFormat.CHANNEL_IN_STEREO : android.media.AudioFormat.CHANNEL_IN_MONO;
        int min = android.media.AudioRecord.getMinBufferSize(sr, ch, android.media.AudioFormat.ENCODING_PCM_16BIT);
        ar = new android.media.AudioRecord(android.media.MediaRecorder.AudioSource.MIC, sr, ch, android.media.AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 8192) * 2);
        ar.startRecording();
        byte[] buf = new byte[3840];
        while (monRun) {
          int n = ar.read(buf, 0, buf.length);
          if (n > 0) measureAudio(buf, n, gainDb);
        }
      } catch (Throwable ignored) {
      } finally {
        if (ar != null) { try { ar.stop(); } catch (Throwable ignored) { } ar.release(); }
        meter.setLevels(-60, -60);
      }
    }, "jd-audio-meter");
    monThread.start();
  }

  void stopAudioMonitor() {
    monRun = false;
    Thread t = monThread; monThread = null;
    if (t != null) { try { t.join(700); } catch (InterruptedException ignored) { } }
  }

  void measureAudio(byte[] pcm) { measureAudio(pcm, pcm.length, 0f); }

  void measureAudio(byte[] pcm, int len, float gainDb) {
    try { quality.audio(pcm, len, gainDb); } catch (Throwable ignored) { }
    long now = SystemClock.uptimeMillis();
    if (now - lastMeter < 45) return;
    lastMeter = now;
    boolean stereo = pb("stereo", true);
    int pl = 0, pr = 0;
    for (int i = 0; i + 1 < len; i += 2) {
      int s = Math.abs((short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8)));
      if (!stereo || ((i / 2) % 2 == 0)) pl = Math.max(pl, s); else pr = Math.max(pr, s);
    }
    if (!stereo) pr = pl;
    float dl = pl <= 0 ? -60 : (float) (20 * Math.log10(pl / 32768.0)) + gainDb;
    float dr = pr <= 0 ? -60 : (float) (20 * Math.log10(pr / 32768.0)) + gainDb;
    meter.setLevels(dl, dr);
  }

  // =====================================================================
  // LOOKS E LUTS
  // =====================================================================
  void applyLook(boolean announce) {
    if (lookFilter == null) return;
    lookFilter.setAmount(pb("lookOn", true) ? pf("amt", 1f) : 0f);
    String lut = ps("lut", "");
    if (!lut.isEmpty()) {
      try {
        Lut l = Lut.parse(readFile(lutFile(lut)));
        lookFilter.setLut(l.rgba, l.size);
        if (announce) toast("LUT " + lut + " ativa");
        return;
      } catch (Throwable e) {
        toast("Não consegui ler a LUT: " + e.getMessage());
        put("lut", "");
      }
    }
    lookFilter.setLook(pi("look", 0));
  }

  File lutDir() { File d = new File(getFilesDir(), "luts"); d.mkdirs(); return d; }
  File lutFile(String name) { return new File(lutDir(), name + ".cube"); }

  ArrayList<String> lutNames() {
    ArrayList<String> out = new ArrayList<>();
    File[] fs = lutDir().listFiles();
    if (fs != null) {
      Arrays.sort(fs, (a, c) -> Long.compare(a.lastModified(), c.lastModified()));
      for (File f : fs) if (f.getName().toLowerCase(Locale.ROOT).endsWith(".cube")) out.add(f.getName().substring(0, f.getName().length() - 5));
    }
    return out;
  }

  String lookName() {
    if (!pb("lookOn", true)) return "Desligado";
    String l = ps("lut", "");
    return l.isEmpty() ? LOOKS[Math.max(0, Math.min(LOOKS.length - 1, pi("look", 0)))] : l;
  }

  static String readFile(File f) throws Exception { try (InputStream in = new FileInputStream(f)) { return readAll(in); } }

  static String readAll(InputStream in) throws Exception {
    ByteArrayOutputStream bo = new ByteArrayOutputStream();
    byte[] buf = new byte[65536]; int n;
    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
    return new String(bo.toByteArray(), StandardCharsets.UTF_8);
  }

  void pickLut() {
    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
    i.addCategory(Intent.CATEGORY_OPENABLE);
    i.setType("*/*");
    i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
    try { startActivityForResult(i, REQ_LUT); } catch (Throwable e) { toast("Não achei um gerenciador de arquivos."); }
  }

  @Override
  protected void onActivityResult(int req, int result, Intent data) {
    super.onActivityResult(req, result, data);
    if (req == LiveStudio.REQ_IMG) {
      if (result == RESULT_OK && data != null && data.getData() != null) studio.onImagePicked(data.getData());
      return;
    }
    if (req == LiveStudio.REQ_VID) {
      if (result == RESULT_OK && data != null && data.getData() != null) studio.onVideoPicked(data.getData());
      return;
    }
    if (req == LiveStudio.REQ_FONT) {
      if (result == RESULT_OK && data != null && data.getData() != null) studio.onFontPicked(data.getData());
      else studio.reopenEditor();
      return;
    }
    if (req != REQ_LUT || result != RESULT_OK || data == null) return;
    ArrayList<Uri> uris = new ArrayList<>();
    if (data.getClipData() != null) for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
    else if (data.getData() != null) uris.add(data.getData());
    String last = null; int okCount = 0;
    for (Uri u : uris) {
      try (InputStream in = getContentResolver().openInputStream(u)) {
        String text = readAll(in);
        Lut.parse(text);
        String name = displayName(u);
        try (OutputStream out = new FileOutputStream(lutFile(name))) { out.write(text.getBytes(StandardCharsets.UTF_8)); }
        last = name; okCount++;
      } catch (Throwable e) {
        toast("LUT inválida: " + e.getMessage());
      }
    }
    if (last != null) {
      put("lut", last); put("lookOn", true);
      applyLook(false);
      toast(okCount == 1 ? "LUT " + last + " instalada" : okCount + " LUTs instaladas");
      if ("lut".equals(openPanel)) showPanel("lut");
      updateTop();
      if (page == 3) buildSettings("");
    }
  }

  String displayName(Uri u) {
    String n = null;
    try (Cursor c = getContentResolver().query(u, new String[]{MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
      if (c != null && c.moveToFirst()) n = c.getString(0);
    } catch (Throwable ignored) { }
    if (n == null) n = "LUT " + (lutNames().size() + 1);
    n = n.replaceAll("(?i)\\.cube$", "").replaceAll("[\\\\/:*?\"<>|]", "_");
    if (n.length() > 40) n = n.substring(0, 40);
    return n;
  }

  // =====================================================================
  // GRAVAÇÃO
  // =====================================================================
  void toggleRec() {
    if (stream == null) return;
    if (tlRunning || (pb("tl", false) && !stream.isRecording())) { toggleTimelapse(); return; }
    if (!stream.isRecording()) {
      File dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES);
      if (dir == null) dir = getFilesDir();
      dir.mkdirs();
      int n = pi("clip", 1); put("clip", n + 1);
      String name = String.format(Locale.US, "JD_A001_C%03d_%s.mp4", n, new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()));
      recPath = new File(dir, name).getAbsolutePath();
      try {
        stopAudioMonitor();
        stream.startRecord(recPath, new RecordController.Listener() {
          @Override public void onStatusChange(RecordController.Status status) { }
          @Override public void onError(Exception e) { ui.post(() -> toast("Erro na gravação: " + (e == null ? "" : e.getMessage()))); }
        });
        recording = true; recStart = SystemClock.elapsedRealtime();
        if (pb("wblock", true)) applyManual();
      } catch (Throwable e) {
        toast("Não consegui gravar: " + e.getMessage());
      }
    } else {
      try { stream.stopRecord(); } catch (Throwable ignored) { }
      recording = false;
      setDim(false);
      ui.postDelayed(this::startAudioMonitor, 500);
      final String p = recPath;
      new Thread(() -> saveToGallery(p)).start();
      if (pb("wblock", true)) applyManual();
    }
    updateRecButton();
  }

  // ---------- Time-lapse: 1 quadro a cada X segundos, vídeo final a 30 fps ----------
  volatile boolean tlRunning = false; volatile TimelapseEncoder tlEnc; android.os.HandlerThread tlThread; volatile android.os.Handler tlH;
  static final long[] TL_MS = {500, 1000, 2000, 5000, 10000, 30000, 60000};
  static final String[] TL_LBL = {"0,5 s", "1 s", "2 s", "5 s", "10 s", "30 s", "1 min"};
  int tlIdx() { return Math.max(0, Math.min(TL_MS.length - 1, pi("tli", 1))); }

  void toggleTimelapse() {
    if (!tlRunning) {
      File dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES);
      if (dir == null) dir = getFilesDir();
      dir.mkdirs();
      int n = pi("clip", 1); put("clip", n + 1);
      recPath = new File(dir, String.format(Locale.US, "JD_TL_C%03d_%s.mp4", n, new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()))).getAbsolutePath();
      tlThread = new android.os.HandlerThread("timelapse"); tlThread.start();
      tlH = new android.os.Handler(tlThread.getLooper());
      tlEnc = null; tlRunning = true;
      recording = true; recStart = SystemClock.elapsedRealtime();
      toast("Time-lapse: 1 quadro a cada " + TL_LBL[tlIdx()]);
      tlTick();
    } else {
      tlRunning = false; recording = false; setDim(false);
      final String p = recPath; final android.os.HandlerThread th = tlThread;
      tlH.post(() -> {
        TimelapseEncoder enc = tlEnc; tlEnc = null;
        if (enc != null) { enc.finish(); saveToGallery(p); }
        else ui.post(() -> toast("Time-lapse muito curto: nenhum quadro captado."));
        th.quitSafely();
      });
    }
    updateRecButton();
  }

  void tlTick() {
    if (!tlRunning || stream == null) return;
    final android.os.Handler h = tlH; final String path = recPath;
    try {
      stream.getGlInterface().takePhoto(bmp -> {
        if (bmp == null || h == null) return;
        h.post(() -> {
          try {
            if (tlRunning) {
              if (tlEnc == null) tlEnc = new TimelapseEncoder(path, bmp.getWidth(), bmp.getHeight(), 30, bitrate());
              tlEnc.addFrame(bmp);
            }
          } catch (Throwable ex) {
            ui.post(() -> toast("Erro no time-lapse: " + ex.getMessage()));
          }
          bmp.recycle();
        });
      });
    } catch (Throwable ignored) { }
    ui.postDelayed(this::tlTick, TL_MS[tlIdx()]);
  }

  void saveToGallery(String path) {
    File src = new File(path);
    if (!src.exists()) return;
    try {
      if (Build.VERSION.SDK_INT >= 29) {
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, src.getName());
        v.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/JDCamera");
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new Exception("sem acesso à galeria");
        try (InputStream in = new FileInputStream(src); OutputStream out = getContentResolver().openOutputStream(uri)) { copy(in, out); }
        v.clear(); v.put(MediaStore.MediaColumns.IS_PENDING, 0);
        getContentResolver().update(uri, v, null, null);
      } else {
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "JDCamera");
        dir.mkdirs();
        File dst = new File(dir, src.getName());
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dst)) { copy(in, out); }
        MediaScannerConnection.scanFile(this, new String[]{dst.getAbsolutePath()}, null, null);
      }
      src.delete();
      ui.post(() -> { toast("Vídeo salvo na galeria (Filmes/JDCamera)"); if (page == 1) loadMedia(); });
    } catch (Throwable e) {
      ui.post(() -> toast("Vídeo salvo em: " + path));
    }
  }

  static void copy(InputStream in, OutputStream out) throws Exception {
    byte[] buf = new byte[1 << 16]; int n;
    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
  }

  void setDim(boolean d) {
    dimmed = d;
    WindowManager.LayoutParams lp = getWindow().getAttributes();
    lp.screenBrightness = d ? 0.02f : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
    getWindow().setAttributes(lp);
  }

  @Override
  public boolean onKeyDown(int keyCode, KeyEvent event) {
    // Volume − como comando do rastreamento de rosto (opcional, em Configurações)
    if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && pb("volface", false) && page == 0) {
      if (event.getRepeatCount() == 0) face.toggle();
      return true;
    }
    if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) && pb("volrec", true) && page == 0) {
      if (event.getRepeatCount() == 0) toggleRec();
      return true;
    }
    return super.onKeyDown(keyCode, event);
  }

  // =====================================================================
  // AO VIVO
  // =====================================================================
  class DestChecker implements ConnectChecker {
    final int i;
    DestChecker(int i) { this.i = i; }
    @Override public void onConnectionStarted(String url) { setState(i, "conectando…"); }
    @Override public void onConnectionSuccess() { setState(i, "no ar"); }
    @Override public void onConnectionFailed(String reason) {
      boolean cfgErr = reason != null && (reason.contains("End of stream") || reason.contains("configure"));
      if (cfgErr && i == 0 && !ytAlt && destKey[0] != null) {
        ytAlt = true;
        setState(i, "tentando servidor seguro…");
        ui.post(() -> {
          try { stream.stopStream(MultiType.RTMP, 0); } catch (Throwable ignored) { }
          try { stream.startStream(MultiType.RTMP, 0, "rtmps://a.rtmps.youtube.com:443/live2/" + destKey[0]); destActive[0] = true; } catch (Throwable ignored) { }
        });
        return;
      }
      boolean retry = false;
      if (!cfgErr) { try { retry = stream.getStreamClient(MultiType.RTMP, i).reTry(5000L, reason, null); } catch (Throwable ignored) { } }
      if (retry) setState(i, "reconectando…");
      else {
        setState(i, "falhou");
        String hint = reason != null && (reason.contains("End of stream") || reason.contains("configure")) ? "\nO servidor fechou a conexão: confira se a chave é da live atual (sem espaços) e se a live foi criada na plataforma." : "";
        ui.post(() -> { toast(DESTS[i][0] + ": " + reason + hint); stopDest(i); });
      }
    }
    @Override public void onDisconnect() { if (destActive[i]) setState(i, "desconectado"); }
    @Override public void onAuthError() { setState(i, "chave recusada"); ui.post(() -> { toast(DESTS[i][0] + ": chave recusada"); stopDest(i); }); }
    @Override public void onAuthSuccess() { }
    @Override public void onNewBitrate(long bitrate) { liveBitrate = bitrate; }
  }

  void setState(int i, String s) { destState[i] = s; ui.post(this::updateLiveStatus); }

  boolean isLive() { for (boolean a : destActive) if (a) return true; return false; }

  void startLive() {
    if (stream == null) return;
    boolean any = false;
    for (int i = 0; i < DESTS.length; i++)
      if (pb("d" + i + "on", false) && !ps("d" + i + "key", "").trim().isEmpty() && !ps("d" + i + "url", DESTS[i][1]).trim().isEmpty()) any = true;
    if (!any) { toast("Ative um destino e cole a URL e a chave."); return; }
    if (stream.isRecording()) { toast("Pare a gravação para iniciar a live (depois você pode gravar junto)."); return; }
    liveForceH264 = true;
    restartCamera();
    ui.postDelayed(this::connectDestinations, 1500);
  }

  String[] destKey = new String[DESTS.length]; volatile boolean ytAlt = false;

  void connectDestinations() {
    int started = 0;
    ytAlt = false;
    stopAudioMonitor();
    for (int i = 0; i < DESTS.length; i++) {
      if (!pb("d" + i + "on", false)) continue;
      String url = ps("d" + i + "url", DESTS[i][1]).trim(), key = ps("d" + i + "key", "").trim();
      if (url.isEmpty() || key.isEmpty()) continue;
      key = key.replaceAll("\\s+", "");
      // YouTube: sempre o servidor principal. O de "backup" (b.rtmp...?backup=1) com a chave colada no fim quebra a conexão.
      if (i == 0 || url.contains("youtube.com")) url = "rtmp://a.rtmp.youtube.com/live2";
      // servidor com "?parametros": a chave entra antes dos parâmetros
      String query = "";
      int qi = url.indexOf('?');
      if (qi >= 0 && i != 0) { query = url.substring(qi); url = url.substring(0, qi); }
      // se a pessoa colou o link completo (servidor + chave) no campo da chave, usa direto
      String endpoint = key.startsWith("rtmp") ? key : url.replaceAll("/+$", "") + "/" + key.replaceAll("^/+", "") + query;
      destKey[i] = key;
      try { stream.startStream(MultiType.RTMP, i, endpoint); destActive[i] = true; destState[i] = "conectando…"; started++; }
      catch (Throwable e) { toast(DESTS[i][0] + ": " + e.getMessage()); }
    }
    if (started == 0) { toast("Não consegui iniciar a live."); liveForceH264 = false; restartCamera(); return; }
    liveStart = SystemClock.elapsedRealtime();
    // se depois de 20 s algum destino ainda estiver "conectando", explica o que verificar
    ui.postDelayed(() -> {
      for (int i = 0; i < DESTS.length; i++) {
        if (destActive[i] && destState[i] != null && destState[i].startsWith("conectando")) {
          toast(DESTS[i][0] + " não respondeu. Confira: URL do servidor completa (rtmp:// ou rtmps://), chave sem espaços, internet ligada e a live criada/aberta na plataforma.");
        }
      }
    }, 20000);
    updateLiveStatus(); updateRecButton();
    if (page == 2) buildLive();
  }

  /** Troca vertical/horizontal durante a live: derruba, reconfigura o vídeo e reconecta sozinho nas mesmas plataformas. */
  void relaunchLive() {
    toast("Mudando a orientação da live… reconectando em alguns segundos.");
    for (int i = 0; i < DESTS.length; i++) {
      if (destActive[i]) { try { stream.stopStream(MultiType.RTMP, i); } catch (Throwable ignored) { } destActive[i] = false; }
      destState[i] = "";
    }
    try { stream.stopStream(); } catch (Throwable ignored) { }
    liveForceH264 = true;
    applyOrientation();
    ui.postDelayed(this::restartCamera, 700);
    ui.postDelayed(this::connectDestinations, 2800);
    updateLiveStatus(); updateRecButton();
  }

  void stopDest(int i) {
    if (!destActive[i]) return;
    try { stream.stopStream(MultiType.RTMP, i); } catch (Throwable ignored) { }
    destActive[i] = false;
    if (!isLive()) finishLive();
    updateLiveStatus();
  }

  void stopLive() {
    for (int i = 0; i < DESTS.length; i++) {
      if (destActive[i]) { try { stream.stopStream(MultiType.RTMP, i); } catch (Throwable ignored) { } destActive[i] = false; }
      destState[i] = "";
    }
    finishLive();
  }

  void finishLive() {
    try { stream.stopStream(); } catch (Throwable ignored) { }
    studio.resetToCamera();
    liveBitrate = 0;
    if (liveForceH264) { liveForceH264 = false; if (!stream.isRecording()) restartCamera(); }
    ui.postDelayed(this::startAudioMonitor, 800);
    updateLiveStatus(); updateRecButton();
    if (page == 2) buildLive();
  }

  // =====================================================================
  // INTERFACE: TELA DA CÂMERA
  // =====================================================================
  void buildUi() {
    root = new FrameLayout(this);
    root.setBackgroundColor(Color.BLACK);

    navBar = new LinearLayout(this);
    navBar.setBackgroundColor(0xFF05070B);
    navBar.setPadding(0, dp(6), 0, dp(6));
    String[] navNames = {"Câmera", "Mídia", "Ao vivo", "Configurações"};
    int[] navIcons = {Views.IconView.CAMERA, Views.IconView.MEDIA, Views.IconView.LIVE, Views.IconView.GEAR};
    for (int i = 0; i < 4; i++) {
      final int ix = i;
      LinearLayout cell = vbox(); cell.setGravity(Gravity.CENTER);
      Views.IconView ic = new Views.IconView(this, navIcons[i]);
      cell.addView(ic, new LinearLayout.LayoutParams(dp(30), dp(26)));
      TextView t = text(navNames[i], 11, DIM); t.setGravity(Gravity.CENTER);
      cell.addView(t);
      cell.setOnClickListener(v -> showPage(ix));
      navBar.addView(cell, new LinearLayout.LayoutParams(0, dp(52), 1));
    }
    root.addView(navBar, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

    pageCamera = new FrameLayout(this);
    FrameLayout.LayoutParams pcl = new FrameLayout.LayoutParams(-1, -1); pcl.bottomMargin = dp(64);
    root.addView(pageCamera, pcl);

    surface = new SurfaceView(this);
    surface.getHolder().addCallback(this);
    pageCamera.addView(surface, new FrameLayout.LayoutParams(-1, -1));
    overlay = new Views.OverlayView(this);
    pageCamera.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
    FrameLayout.LayoutParams sbl = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP); sbl.topMargin = dp(126);
    pageCamera.addView(studio.buildBar(), sbl);
    pageCamera.addView(quality.buildBanner());   // avisos de foco/ruído: só na tela, nunca na live
    surface.setOnTouchListener(this::onPreviewTouch);

    LinearLayout top = vbox();
    topBar = top;
    GradientDrawable tg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xE6000000, 0x00000000});
    top.setBackground(tg);
    top.setPadding(dp(10), dp(8), dp(10), dp(18));
    LinearLayout r1 = new LinearLayout(this); r1.setGravity(Gravity.CENTER_VERTICAL);
    tFormat = text("4K\n16:9", 10, Color.BLACK); tFormat.setGravity(Gravity.CENTER); tFormat.setTypeface(Typeface.DEFAULT_BOLD);
    tFormat.setBackground(round(Color.WHITE, 6)); tFormat.setPadding(dp(6), dp(2), dp(6), dp(2)); tFormat.setLineSpacing(0, 0.85f);
    // toque no selo "FHD 9:16 / 16:9" troca vertical ⇄ horizontal na hora (como na Blackmagic)
    tFormat.setOnClickListener(v -> { if (stream != null && stream.isRecording()) { toast("Pare a gravação para mudar."); return; } put("vert", !vert()); onSettingChanged("vert", true); });
    tFormat.setOnLongClickListener(v -> { showPage(3); return true; });
    r1.addView(tFormat);
    tTime = text("00:00:00:00", 28, INK); tTime.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    tTime.setPadding(dp(10), 0, 0, 0);
    r1.addView(tTime, new LinearLayout.LayoutParams(0, -2, 1));
    tLive = text("AO VIVO", 12, Color.WHITE); tLive.setTypeface(Typeface.DEFAULT_BOLD);
    tLive.setBackground(round(REC, 6)); tLive.setPadding(dp(8), dp(3), dp(8), dp(3)); tLive.setVisibility(View.GONE);
    r1.addView(tLive);
    // rastreamento de rosto: toque liga/desliga, segurar abre as opções
    iFace = new Views.IconView(this, Views.IconView.FACE);
    iFace.setOnClickListener(v -> face.toggle());
    iFace.setOnLongClickListener(v -> { faceOptions(); return true; });
    r1.addView(iFace, new LinearLayout.LayoutParams(dp(40), dp(40)));
    iTorch = new Views.IconView(this, Views.IconView.TORCH);
    iTorch.setOnClickListener(v -> toggleTorch());
    r1.addView(iTorch, new LinearLayout.LayoutParams(dp(40), dp(40)));
    Views.IconView flip = new Views.IconView(this, Views.IconView.FLIP);
    flip.setOnClickListener(v -> switchCamera(null));
    r1.addView(flip, new LinearLayout.LayoutParams(dp(40), dp(40)));
    top.addView(r1);
    paramRow = new LinearLayout(this);
    paramRow.setPadding(0, dp(8), 0, 0);
    String[][] params = {{"lens", "LENTE"}, {"fps", "FPS"}, {"shutter", "OBTUR."}, {"iris", "ÍRIS"}, {"iso", "ISO"}, {"wb", "WB"}, {"tint", "TOM"}};
    for (String[] pmt : params) {
      LinearLayout cell = vbox(); cell.setTag(pmt[0]);
      cell.setPadding(dp(6), dp(4), dp(4), dp(5));
      LinearLayout lr = new LinearLayout(this); lr.setGravity(Gravity.CENTER_VERTICAL);
      TextView l = text(pmt[1], 10, 0xFFD0D4DC); l.setTypeface(Typeface.DEFAULT_BOLD); lr.addView(l);
      TextView a = text("A", 8, Color.WHITE); a.setTag("a"); a.setTypeface(Typeface.DEFAULT_BOLD);
      a.setBackground(round(Views.BLUE, 3)); a.setPadding(dp(3), 0, dp(3), 0);
      LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-2, -2); al.leftMargin = dp(4);
      lr.addView(a, al);
      cell.addView(lr);
      TextView v = text("—", 15, INK); v.setTag("v"); v.setTypeface(Typeface.DEFAULT_BOLD); v.setSingleLine(true);
      cell.addView(v);
      cell.setOnClickListener(x -> togglePanel(pmt[0]));
      paramRow.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
    }
    top.addView(paramRow);
    tStatus = text("", 12, OK);
    tStatus.setBackground(round(0xCC000000, 8)); tStatus.setPadding(dp(10), dp(5), dp(10), dp(5));
    tStatus.setVisibility(View.GONE);
    LinearLayout.LayoutParams stl = new LinearLayout.LayoutParams(-2, -2); stl.topMargin = dp(6); stl.gravity = Gravity.CENTER_HORIZONTAL;
    top.addView(tStatus, stl);
    pageCamera.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

    LinearLayout bottom = vbox();
    FrameLayout info = new FrameLayout(this);
    info.setPadding(dp(8), 0, dp(8), dp(6));
    hist = new Views.HistogramView(this);
    hist.setOnClickListener(v -> togglePanel("info"));
    info.addView(hist, new FrameLayout.LayoutParams(dp(150), dp(62), Gravity.START));
    meter = new Views.MeterView(this);
    meter.setOnClickListener(v -> togglePanel("audio"));
    info.addView(meter, new FrameLayout.LayoutParams(dp(150), dp(62), Gravity.END));
    bottom.addView(info, new LinearLayout.LayoutParams(-1, -2));
    panelHolder = new FrameLayout(this);
    panelHolder.setBackgroundColor(PANEL);
    panelHolder.setVisibility(View.GONE);
    bottom.addView(panelHolder, new LinearLayout.LayoutParams(-1, -2));

    LinearLayout tools = new LinearLayout(this);
    tools.setGravity(Gravity.CENTER_VERTICAL);
    tools.setBackgroundColor(BAR);
    tools.setPadding(dp(6), dp(8), dp(6), dp(8));
    iFocus = tool(tools, Views.IconView.FOCUS, () -> togglePanel("focus"));
    iLut = tool(tools, Views.IconView.LUT, () -> togglePanel("lut"));
    iLens = tool(tools, Views.IconView.LENS, () -> togglePanel("lens"));
    FrameLayout recWrap = new FrameLayout(this);
    GradientDrawable ring = new GradientDrawable(); ring.setShape(GradientDrawable.OVAL); ring.setColor(0); ring.setStroke(dp(3), Color.WHITE);
    recWrap.setBackground(ring);
    bRec = new TextView(this); bRec.setGravity(Gravity.CENTER); bRec.setTextColor(Color.WHITE);
    recWrap.addView(bRec, new FrameLayout.LayoutParams(dp(46), dp(46), Gravity.CENTER));
    recWrap.setOnClickListener(v -> toggleRec());
    bRec.setOnClickListener(v -> toggleRec());
    tools.addView(recWrap, new LinearLayout.LayoutParams(dp(66), dp(66)));
    iEv = tool(tools, Views.IconView.EV, () -> togglePanel("ev")); iEv.setBadge("A");
    iAe = tool(tools, Views.IconView.AE, () -> togglePanel("dof"));
    iAe.setBadge("A");
    iGuides = tool(tools, Views.IconView.GUIDES, () -> togglePanel("guides"));
    bottom.addView(tools, new LinearLayout.LayoutParams(-1, -2));
    toolsBar = tools; bottomBox = bottom; recWrapView = recWrap;
    pageCamera.addView(bottom, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

    pageMedia = buildMediaPage();
    pageLive = buildLivePage();
    pageSettings = buildSettingsPage();
    for (View p : new View[]{pageMedia, pageLive, pageSettings}) {
      FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -1); lp.bottomMargin = dp(64);
      p.setVisibility(View.GONE);
      root.addView(p, lp);
    }

    setContentView(root);
    root.setOnApplyWindowInsetsListener((v, ins) -> {
      v.setPadding(ins.getSystemWindowInsetLeft(), ins.getSystemWindowInsetTop(), ins.getSystemWindowInsetRight(), ins.getSystemWindowInsetBottom());
      return ins.consumeSystemWindowInsets();
    });
    root.requestApplyInsets();
    applyOverlayPrefs();
    applyLandscapeLayout();
    updateParams(); updateRecButton(); updateTop(); showPage(0);
  }

  LinearLayout toolsBar, bottomBox; View recWrapView;

  /**
   * Horizontal (celular deitado): botões numa coluna à direita, como na Blackmagic, para não tampar a imagem.
   * Vertical: barra de botões embaixo, como antes.
   */
  void applyLandscapeLayout() {
    if (navBar == null || toolsBar == null) return;
    boolean land = getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    int nav = dp(60), side = dp(64);
    navBar.setOrientation(land ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
    navBar.setLayoutParams(land ? new FrameLayout.LayoutParams(nav, -1, Gravity.END) : new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
    for (int i = 0; i < navBar.getChildCount(); i++) {
      LinearLayout cell = (LinearLayout) navBar.getChildAt(i);
      cell.setLayoutParams(land ? new LinearLayout.LayoutParams(-1, 0, 1) : new LinearLayout.LayoutParams(0, dp(52), 1));
      cell.getChildAt(1).setVisibility(land ? View.GONE : View.VISIBLE);
    }
    for (View p : new View[]{pageCamera, pageMedia, pageLive, pageSettings}) {
      if (p == null) continue;
      FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -1);
      if (land) lp.rightMargin = nav; else lp.bottomMargin = dp(64);
      p.setLayoutParams(lp);
    }
    android.view.ViewGroup parent = (android.view.ViewGroup) toolsBar.getParent();
    if (parent != null) parent.removeView(toolsBar);
    toolsBar.setOrientation(land ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
    toolsBar.setPadding(land ? dp(4) : dp(6), land ? dp(4) : dp(8), land ? dp(4) : dp(6), land ? dp(4) : dp(8));
    for (int i = 0; i < toolsBar.getChildCount(); i++) {
      View c = toolsBar.getChildAt(i);
      LinearLayout.LayoutParams lp;
      if (c == recWrapView) { lp = new LinearLayout.LayoutParams(dp(land ? 54 : 66), dp(land ? 54 : 66)); lp.gravity = Gravity.CENTER; }
      else lp = land ? new LinearLayout.LayoutParams(-1, 0, 1) : new LinearLayout.LayoutParams(0, dp(48), 1);
      c.setLayoutParams(lp);
    }
    if (land) pageCamera.addView(toolsBar, new FrameLayout.LayoutParams(side, -1, Gravity.END));
    else bottomBox.addView(toolsBar, new LinearLayout.LayoutParams(-1, -2));
    FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
    if (land) bl.rightMargin = side;
    bottomBox.setLayoutParams(bl);
    FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
    if (land) tl.rightMargin = side;
    topBar.setLayoutParams(tl);
    topBar.setPadding(dp(10), land ? dp(4) : dp(8), dp(10), land ? dp(8) : dp(18));
  }

  Views.IconView tool(LinearLayout row, int type, Runnable r) {
    Views.IconView v = new Views.IconView(this, type);
    v.setOnClickListener(x -> r.run());
    row.addView(v, new LinearLayout.LayoutParams(0, dp(48), 1));
    return v;
  }

  void showPage(int p) {
    page = p;
    pageCamera.setVisibility(p == 0 ? View.VISIBLE : View.INVISIBLE);
    pageMedia.setVisibility(p == 1 ? View.VISIBLE : View.GONE);
    pageLive.setVisibility(p == 2 ? View.VISIBLE : View.GONE);
    pageSettings.setVisibility(p == 3 ? View.VISIBLE : View.GONE);
    for (int i = 0; i < navBar.getChildCount(); i++) {
      LinearLayout cell = (LinearLayout) navBar.getChildAt(i);
      boolean on = i == p;
      ((Views.IconView) cell.getChildAt(0)).setColor(on ? ACC : DIM);
      ((TextView) cell.getChildAt(1)).setTextColor(on ? ACC : DIM);
      cell.setBackground(on ? round(0x22FFB020, 12) : null);
    }
    if (p == 1) loadMedia();
    if (p == 2) buildLive();
    if (p == 3) buildSettings("");
  }

  boolean onPreviewTouch(View v, MotionEvent e) {
    if (cam == null) return true;
    if (e.getPointerCount() > 1) {
      try { cam.setZoom(e); zoom = cam.getZoom(); updateParams(); } catch (Throwable ignored) { }
      return true;
    }
    if (e.getAction() == MotionEvent.ACTION_DOWN) downX = e.getX();
    if (e.getAction() == MotionEvent.ACTION_UP) {
      float dx = e.getX() - downX;
      long dt = e.getEventTime() - e.getDownTime();
      if (recording && pb("dim", true) && dt < 600 && Math.abs(dx) > dp(60)) { setDim(dx > 0); return true; }
      if (dt < 300 && Math.abs(dx) < dp(12)) {
        if (openPanel != null) { closePanel(); return true; }
        if (focus == null) { try { cam.tapToFocus(v, e); } catch (Throwable ignored) { } }
        overlay.focusAt(e.getX(), e.getY());
        if (baseFilter != null && pf("blur", 0f) > 0f) {
          baseFilter.setFocusPoint(e.getX() / v.getWidth(), 1f - e.getY() / v.getHeight());
        }
      }
    }
    return true;
  }

  void updateFaceIcon() {
    if (iFace != null) { iFace.setActive(face.on); iFace.setBadge(face.on ? "A" : null); }
  }

  /** Segurar o botão de rosto: escolher enquadramento e velocidade sem sair da câmera. */
  void faceOptions() {
    String[] items = new String[FaceTrack.FRAME_NAMES.length + FaceTrack.SPEED_NAMES.length];
    for (int i = 0; i < FaceTrack.FRAME_NAMES.length; i++)
      items[i] = (face.frame() == i ? "● " : "○ ") + "Enquadrar: " + FaceTrack.FRAME_NAMES[i];
    int sp0 = Math.max(0, Math.min(2, pi("ftspeed", 1)));
    for (int i = 0; i < FaceTrack.SPEED_NAMES.length; i++)
      items[FaceTrack.FRAME_NAMES.length + i] = (sp0 == i ? "● " : "○ ") + "Velocidade: " + FaceTrack.SPEED_NAMES[i];
    new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle("Rastreamento de rosto")
        .setItems(items, (d, w) -> {
          if (w < FaceTrack.FRAME_NAMES.length) put("ftframe", w);
          else put("ftspeed", w - FaceTrack.FRAME_NAMES.length);
          if (!face.on) face.start();
        })
        .setPositiveButton(face.on ? "Desligar" : "Ligar", (d, w) -> face.toggle())
        .setNegativeButton("Fechar", null)
        .show();
  }

  void toggleTorch() {
    if (cam == null) return;
    try { if (torch) cam.disableLantern(); else cam.enableLantern(); torch = !torch; } catch (Throwable e) { toast("Sem lanterna nesta câmera."); }
    iTorch.setActive(torch);
  }

  void switchCamera(String id) {
    if (cam == null) return;
    final String prev = String.valueOf(cam.getCurrentCameraId());
    final long t0 = SystemClock.uptimeMillis();
    try { if (id == null) cam.switchCamera(); else cam.openCameraId(id); } catch (Throwable e) { toast("Não deu para trocar de câmera."); }
    // se a lente escolhida não abrir (a Samsung bloqueia algumas para outros apps), volta para a anterior
    if (id != null) ui.postDelayed(() -> {
      if (lastResultMs < t0 && !prev.equals(id)) {
        toast("O celular não liberou essa lente para outros apps. Use o zoom (0,6x / 3x / 10x) da câmera principal.");
        try { cam.openCameraId(prev); } catch (Throwable ignored) { }
        ui.postDelayed(this::afterCameraOpen, 900);
      }
    }, 2600);
    shutterNs = null; iso = null; autoIso = 0; focus = null; zoom = 1f; torch = false; iTorch.setActive(false);
    ui.postDelayed(this::afterCameraOpen, 900);
  }

  String shutterText(long ns) {
    if ("angle".equals(ps("shmode", "speed"))) return Math.round(360.0 * fps() * ns / 1e9) + "°";
    double s = ns / 1e9;
    return s >= 0.4 ? String.format(Locale.US, "%.1f\"", s) : "1/" + Math.round(1 / s);
  }

  String paramValue(String k) {
    switch (k) {
      case "lens": return focalEq > 0 ? Math.round(focalEq * zoom) + "mm" : String.format(Locale.US, "%.1fx", zoom);
      case "fps": return String.valueOf(fps());
      case "shutter": return shutterText(shutterNs != null ? shutterNs : (lastExp != null ? lastExp : 1_000_000_000L / (2L * fps())));
      case "iris": return fNumber > 0 ? String.format(Locale.US, "f%.1f", fNumber).replace('.', ',') : "—";
      case "iso": return String.valueOf(iso != null ? iso : (lastIso != null ? lastIso : 0));
      case "wb": return wbK != null ? wbK + "K" : "AUTO";
      case "tint": return String.valueOf(tint);
      default: return "";
    }
  }

  boolean paramAuto(String k) {
    switch (k) {
      case "shutter": return shutterNs == null;
      case "iso": return iso == null;
      case "wb": return wbK == null;
      default: return false;
    }
  }

  void updateParams() {
    if (paramRow == null) return;
    for (int i = 0; i < paramRow.getChildCount(); i++) {
      View cell = paramRow.getChildAt(i);
      String k = (String) cell.getTag();
      TextView v = cell.findViewWithTag("v");
      TextView a = cell.findViewWithTag("a");
      v.setText(paramValue(k));
      a.setVisibility(paramAuto(k) ? View.VISIBLE : View.GONE);
      boolean sel = k.equals(openPanel);
      cell.setBackground(sel ? round(Views.BLUE, 6) : null);
      v.setTextColor("iris".equals(k) ? 0xFF9AA0AC : INK);
    }
    iEv.setBadge(ev == 0 ? "A" : evText());
    iAe.setBadge(focus == null ? "A" : "M");
    iAe.setActive("dof".equals(openPanel));
    iLut.setActive(pb("lookOn", true) && (pi("look", 0) != 0 || !ps("lut", "").isEmpty()));
    iFocus.setActive(focus != null || pf("blur", 0f) > 0);
    iGuides.setActive(pf("guide", 0f) > 0);
  }

  String evText() {
    double st = evStep != null ? evStep.doubleValue() : 1.0 / 3;
    double v = ev * st;
    return (v > 0 ? "+" : "") + String.format(Locale.US, "%.1f", v).replace('.', ',');
  }

  void updateTop() {
    if (tFormat == null) return;
    int r = res();
    if (camSize != null && !isLive()) r = camSize[1];
    tFormat.setText((r == 2160 ? "4K" : r == 720 ? "HD" : "FHD") + "\n" + (vert() ? "9:16" : "16:9"));
  }

  void updateRecButton() {
    GradientDrawable g = new GradientDrawable();
    g.setColor(recording ? REC : 0xFF8B0F14);
    if (recording) g.setCornerRadius(dp(8)); else g.setShape(GradientDrawable.OVAL);
    bRec.setBackground(g);
    tLive.setVisibility(isLive() ? View.VISIBLE : View.GONE);
  }

  void updateLiveStatus() {
    studio.refreshBar();
    StringBuilder s = new StringBuilder();
    for (int i = 0; i < DESTS.length; i++) if (destActive[i]) {
      if (s.length() > 0) s.append("  ·  ");
      s.append(DESTS[i][0]).append(": ").append(destState[i]);
    }
    if (s.length() > 0 && liveBitrate > 0) s.append(String.format(Locale.US, "  ·  %.1f Mb/s", liveBitrate / 1e6));
    tStatus.setText(s.toString());
    tStatus.setVisibility(s.length() > 0 && pb("livestatus", true) ? View.VISIBLE : View.GONE);
    updateRecButton();
    if (page == 2 && liveStatusView != null) liveStatusView.setText(s.length() > 0 ? s.toString() : "Fora do ar");
  }

  final Runnable ticker = new Runnable() {
    @Override public void run() {
      int f = Math.max(1, fps());
      if (recording) { tTime.setText(tc(SystemClock.elapsedRealtime() - recStart, f)); tTime.setTextColor(REC); }
      else if ("clock".equals(ps("tcmode", "rec"))) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        long ms = ((c.get(java.util.Calendar.HOUR_OF_DAY) * 60L + c.get(java.util.Calendar.MINUTE)) * 60 + c.get(java.util.Calendar.SECOND)) * 1000 + c.get(java.util.Calendar.MILLISECOND);
        tTime.setText(tc(ms, f)); tTime.setTextColor(INK);
      } else { tTime.setText("00:00:00:00"); tTime.setTextColor(INK); }
      if (isLive()) { tLive.setText("AO VIVO " + tc(SystemClock.elapsedRealtime() - liveStart, f).substring(0, 8)); updateLiveStatus(); }
      if (paramRow != null && (shutterNs == null || iso == null)) updateParams();
      if ("info".equals(openPanel)) updateInfoPanel();
      ui.postDelayed(this, 250);
    }
  };

  static String tc(long ms, int fps) {
    long s = ms / 1000; int fr = (int) ((ms % 1000) * fps / 1000);
    return String.format(Locale.US, "%02d:%02d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60, fr);
  }

  // =====================================================================
  // PAINÉIS (régua + presets)
  // =====================================================================
  void togglePanel(String k) {
    if (k.equals(openPanel)) closePanel(); else showPanel(k);
  }

  void closePanel() { openPanel = null; panelHolder.removeAllViews(); panelHolder.setVisibility(View.GONE); landInfo(); updateParams(); }

  /** Deitado: com um painel aberto (exposição, ISO, foco…) esconde histograma/áudio para o painel caber na tela. */
  void landInfo() {
    if (bottomBox == null || bottomBox.getChildCount() == 0) return;
    boolean land = getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    bottomBox.getChildAt(0).setVisibility(land && openPanel != null ? View.GONE : View.VISIBLE);
  }

  interface F { double f(double x); }
  interface Set { void s(double v); }
  interface Fmt { String f(double v); }

  /** Painel padrão: régua com agulha. */
  LinearLayout rulerPanel(boolean log, double min, double max, double cur, boolean isAuto, Fmt fmt,
                          String[] scaleLabels, double[] scaleVals, Set onSet) {
    LinearLayout box = vbox();
    final double mn = log ? Math.max(min, 1e-9) : min;
    final Views.RulerView rv = new Views.RulerView(this);
    F toPos = v -> max <= mn ? 0 : (log ? Math.log(Math.max(v, mn) / mn) / Math.log(max / mn) : (v - mn) / (max - mn));
    F toVal = p -> log ? mn * Math.pow(max / mn, p) : mn + (max - mn) * p;
    if (scaleLabels != null) {
      float[] ps = new float[scaleVals.length];
      for (int i = 0; i < scaleVals.length; i++) ps[i] = (float) toPos.f(scaleVals[i]);
      rv.setScale(scaleLabels, ps);
    }
    rv.setPos((float) toPos.f(cur));
    rv.setValue(fmt.f(cur), isAuto);
    rv.setListener(p -> { double v = toVal.f(p); onSet.s(v); rv.setValue(fmt.f(v), false); updateParams(); });
    box.addView(rv, new LinearLayout.LayoutParams(-1, dp(84)));
    return box;
  }

  LinearLayout presetRow(LinearLayout parent) {
    LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(dp(8), 0, dp(8), dp(8));
    HorizontalScrollView hs = new HorizontalScrollView(this); hs.setHorizontalScrollBarEnabled(false);
    LinearLayout chips = new LinearLayout(this); chips.setGravity(Gravity.CENTER_VERTICAL);
    chips.setTag("chips");
    hs.addView(chips);
    row.addView(hs, new LinearLayout.LayoutParams(0, -2, 1));
    parent.addView(row);
    return row;
  }

  LinearLayout chipsOf(LinearLayout row) { return (LinearLayout) row.findViewWithTag("chips"); }

  TextView addPreset(LinearLayout row, String label, boolean on, Runnable r) {
    TextView c = chip(label, on);
    c.setOnClickListener(v -> r.run());
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.rightMargin = dp(6);
    chipsOf(row).addView(c, lp);
    return c;
  }

  void addIconPreset(LinearLayout row, int icon, boolean on, Runnable r) {
    Views.IconView v = new Views.IconView(this, icon);
    v.setActive(on);
    v.setBackground(round(on ? 0x332F8CFF : 0, 8));
    v.setOnClickListener(x -> r.run());
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(40)); lp.rightMargin = dp(4);
    chipsOf(row).addView(v, lp);
  }

  void addAuto(LinearLayout row, boolean on, Runnable r) {
    TextView a = text("AUTO", 13, on ? Color.WHITE : INK);
    a.setTypeface(Typeface.DEFAULT_BOLD); a.setGravity(Gravity.CENTER);
    a.setBackground(round(on ? Views.BLUE : CHIP, 6));
    a.setPadding(dp(14), dp(10), dp(14), dp(10));
    a.setOnClickListener(v -> r.run());
    row.addView(a);
  }

  void showPanel(String k) {
    if (cam == null && !k.equals("guides") && !k.equals("lut") && !k.equals("info")) return;
    openPanel = k;
    panelHolder.removeAllViews();
    View content = null;
    switch (k) {
      case "fps": {
        LinearLayout box = vbox(); box.setPadding(0, dp(10), 0, 0);
        TextView t = text("Quadros por segundo  ·  " + res() + "p", 13, DIM); t.setPadding(dp(12), 0, 0, dp(8)); box.addView(t);
        LinearLayout row = presetRow(box);
        for (int f : new int[]{24, 25, 30, 50, 60}) addPreset(row, f + " fps", f == fps(), () -> {
          if (f == fps()) return;
          if (stream.isRecording() || isLive()) { toast("Pare a gravação/live antes."); return; }
          put("fps", f); shutterNs = null; restartCamera(); showPanel("fps");
        });
        content = box; break;
      }
      case "shutter": {
        if (!manualSensor || expRange == null) { unsupported("obturador manual"); return; }
        long frame = 1_000_000_000L / fps();
        double min = Math.max(expRange.getLower(), 1_000_000_000L / 8000), max = Math.min(expRange.getUpper(), frame);
        long cur = shutterNs != null ? shutterNs : (lastExp != null ? lastExp : frame / 2);
        int[] dens = {30, 50, 60, 100, 120, 250, 500, 1000, 2000};
        ArrayList<String> labs = new ArrayList<>(); ArrayList<Double> vals = new ArrayList<>();
        for (int d : dens) { double ns = 1e9 / d; if (ns >= min && ns <= max) { labs.add("1/" + d); vals.add(ns); } }
        double[] vv = new double[vals.size()]; for (int i = 0; i < vv.length; i++) vv[i] = vals.get(i);
        LinearLayout box = rulerPanel(true, min, max, cur, shutterNs == null, v -> shutterText((long) v), labs.toArray(new String[0]), vv,
            v -> { shutterNs = (long) v; applyManual(); });
        LinearLayout row = presetRow(box);
        int f = fps();
        int[] pre = f >= 50 ? new int[]{f * 2, 120, 250} : new int[]{f * 2, 50, 60, 100};
        for (int d : pre) {
          long ns = 1_000_000_000L / d;
          if (ns < min || ns > max) continue;
          addPreset(row, "1/" + d + (d == f * 2 ? " (180°)" : ""), shutterNs != null && Math.abs(shutterNs - ns) < ns / 40, () -> { shutterNs = ns; applyManual(); showPanel("shutter"); });
        }
        addAuto(row, shutterNs == null, () -> { shutterNs = null; applyManual(); showPanel("shutter"); });
        content = box; break;
      }
      case "iso": {
        if (!manualSensor || isoRange == null) { unsupported("ISO manual"); return; }
        int cur = iso != null ? iso : (lastIso != null ? lastIso : 400);
        ArrayList<String> labs = new ArrayList<>(); ArrayList<Double> vals = new ArrayList<>();
        for (int v : new int[]{50, 100, 200, 400, 800, 1600, 3200, 6400}) if (v >= isoRange.getLower() && v <= isoRange.getUpper()) { labs.add(String.valueOf(v)); vals.add((double) v); }
        double[] vv = new double[vals.size()]; for (int i = 0; i < vv.length; i++) vv[i] = vals.get(i);
        LinearLayout box = rulerPanel(true, isoRange.getLower(), isoRange.getUpper(), cur, iso == null, v -> String.valueOf(Math.round(v)),
            labs.toArray(new String[0]), vv, v -> { iso = (int) Math.round(v); applyManual(); });
        LinearLayout row = presetRow(box);
        for (int v : new int[]{100, 200, 400, 800, 1600, 3200}) {
          if (v < isoRange.getLower() || v > isoRange.getUpper()) continue;
          addPreset(row, String.valueOf(v), iso != null && iso == v, () -> { iso = v; applyManual(); showPanel("iso"); });
        }
        addAuto(row, iso == null, () -> { iso = null; applyManual(); showPanel("iso"); });
        content = box; break;
      }
      case "wb": {
        int cur = wbK != null ? wbK : 5600;
        LinearLayout box = rulerPanel(false, 2500, 10000, cur, wbK == null, v -> (Math.round(v / 50) * 50) + "K",
            new String[]{"3000K", "4000K", "5000K", "6000K", "7000K", "8000K", "9000K"}, new double[]{3000, 4000, 5000, 6000, 7000, 8000, 9000},
            v -> { wbK = (int) (Math.round(v / 50) * 50); applyManual(); });
        LinearLayout row = presetRow(box);
        int[] icons = {Views.IconView.CLOUD, Views.IconView.SHADE, Views.IconView.FLUO, Views.IconView.SUN, Views.IconView.BULB};
        int[] ks = {6500, 7500, 4000, 5600, 3200};
        for (int i = 0; i < icons.length; i++) {
          final int kk = ks[i];
          addIconPreset(row, icons[i], wbK != null && wbK == kk, () -> { wbK = kk; applyManual(); showPanel("wb"); });
        }
        Views.IconView lock = new Views.IconView(this, Views.IconView.LOCK);
        lock.setActive(awbLock);
        lock.setOnClickListener(v -> { awbLock = !awbLock; applyManual(); showPanel("wb"); toast(awbLock ? "Balanço de branco travado" : "Balanço de branco destravado"); });
        row.addView(lock, new LinearLayout.LayoutParams(dp(44), dp(40)));
        addAuto(row, wbK == null, () -> { wbK = null; applyManual(); showPanel("wb"); });
        content = box; break;
      }
      case "tint": {
        LinearLayout box = rulerPanel(false, -10, 10, tint, false, v -> String.valueOf(Math.round(v)),
            new String[]{"-10", "-5", "0", "5", "10"}, new double[]{-10, -5, 0, 5, 10}, v -> { tint = (int) Math.round(v); applyBase(); });
        LinearLayout row = presetRow(box);
        chipsOf(row).addView(text("−  verde      ·      magenta  +", 12, DIM));
        addAuto(row, tint == 0, () -> { tint = 0; applyBase(); showPanel("tint"); });
        content = box; break;
      }
      case "ev": {
        if (evRange == null || evRange.getLower().equals(evRange.getUpper())) { unsupported("compensação de exposição"); return; }
        double st = evStep != null ? evStep.doubleValue() : 1.0 / 3;
        LinearLayout box = rulerPanel(false, evRange.getLower(), evRange.getUpper(), ev, ev == 0,
            v -> { double x = Math.round(v) * st; return (x > 0 ? "+" : "") + String.format(Locale.US, "%.1f", x).replace('.', ','); },
            new String[]{"-2", "-1", "0", "+1", "+2"}, new double[]{-2 / st, -1 / st, 0, 1 / st, 2 / st},
            v -> { ev = (int) Math.round(v); applyManual(); });
        LinearLayout row = presetRow(box);
        chipsOf(row).addView(text("Compensação de exposição (EV)", 12, DIM));
        addPreset(row, aeLock ? "AE travada" : "Travar AE", aeLock, () -> { aeLock = !aeLock; applyManual(); updateParams(); showPanel("ev"); });
        addAuto(row, ev == 0, () -> { ev = 0; applyManual(); showPanel("ev"); });
        content = box; break;
      }
      case "iris": {
        toast(fNumber > 0 ? String.format(Locale.US, "A abertura desta lente é fixa (f/%.1f). Para desfocar o fundo use FOCO → Desfoque de fundo.", fNumber) : "Abertura fixa nesta lente.");
        openPanel = null; return;
      }
      case "lens": content = lensPanel(); break;
      case "dof": content = dofPanel(); break;
      case "focus": content = focusPanel(); break;
      case "lut": content = lutPanel(); break;
      case "audio": content = audioPanel(); break;
      case "guides": content = guidesPanel(); break;
      case "info": content = infoPanel(); break;
      default: break;
    }
    if (content == null) { openPanel = null; return; }
    panelHolder.addView(content, new FrameLayout.LayoutParams(-1, -2));
    panelHolder.setVisibility(View.VISIBLE);
    landInfo();
    updateParams();
  }

  void unsupported(String what) {
    toast("Este celular não libera " + what + " para apps. Fica no automático.");
    closePanel();
  }

  View lensPanel() {
    LinearLayout box;
    if (zoomRange != null && zoomRange.getUpper() > zoomRange.getLower()) {
      float zmin = zoomRange.getLower(), zmax = Math.min(zoomRange.getUpper(), 30f);
      ArrayList<String> labs = new ArrayList<>(); ArrayList<Double> vals = new ArrayList<>();
      for (float z : new float[]{1f, 2f, 3f, 5f, 10f, 20f}) if (z >= zmin && z <= zmax) { labs.add((int) z + "x"); vals.add((double) z); }
      double[] vv = new double[vals.size()]; for (int i = 0; i < vv.length; i++) vv[i] = vals.get(i);
      box = rulerPanel(zmin > 0, zmin, zmax, zoom, false, v -> String.format(Locale.US, "%.1fx", v).replace('.', ','), labs.toArray(new String[0]), vv,
          v -> { face.stop(true); zoom = (float) v; try { cam.setZoom(zoom); } catch (Throwable ignored) { } });
    } else {
      box = vbox(); box.setPadding(0, dp(10), 0, 0);
    }
    LinearLayout row = presetRow(box);
    if (zoomRange != null) {
      float zmin = zoomRange.getLower(), zmax = zoomRange.getUpper();
      float tele = Math.min(10.5f, zmax);
      float[] zs = {zmin < 0.95f ? zmin : -1f, 1f, 2f, 3f, tele >= 5f ? tele : -1f};
      for (float z : zs) {
        if (z <= 0 || z > zmax + 0.01f) continue;
        String lab = (focalEq > 0 ? Math.round(focalEq * z) + "mm  " : "") + String.format(Locale.US, "%.1fx", z).replace(".0x", "x").replace('.', ',');
        addPreset(row, lab, Math.abs(zoom - z) < 0.06f, () -> {
          face.stop(true);
          zoom = z;
          try { cam.setZoom(z); } catch (Throwable ignored) { }
          updateParams(); showPanel("lens");
        });
      }
    }
    String cur = String.valueOf(cam.getCurrentCameraId());
    for (String[] l : lenses) {
      if (l[0].equals(cur)) continue;
      addPreset(row, l[1], false, () -> {
        if (stream.isRecording()) { toast("Pare a gravação para trocar de lente."); return; }
        switchCamera(l[0]); ui.postDelayed(() -> showPanel("lens"), 1200);
      });
    }
    if (lenses.isEmpty()) addPreset(row, "Trocar câmera", false, () -> switchCamera(null));
    return box;
  }

  /** Foco e desfoque, como a régua de foco da Blackmagic: distância (∞ … perto) + quanto o fundo desfoca. */
  View dofPanel() {
    LinearLayout box = vbox();
    if (minFocus > 0) {
      double cur = focus != null ? focus : (lastFocus != null ? lastFocus : 0);
      box.addView(rulerPanel(false, 0, minFocus, cur, focus == null,
          v -> v < 0.01 ? "∞" : (1 / v >= 1 ? String.format(Locale.US, "%.1fm", 1 / v) : Math.round(100 / v) + "cm").replace('.', ','),
          new String[]{"∞", "5m", "2m", "1m", "50cm"}, new double[]{0, 0.2, 0.5, 1, 2},
          v -> { focus = (float) v; applyManual(); updateParams(); }));
      LinearLayout row = presetRow(box);
      chipsOf(row).addView(text("Foco  ", 12, DIM));
      addPreset(row, "∞", focus != null && focus < 0.01f, () -> { focus = 0f; applyManual(); showPanel("dof"); });
      addAuto(row, focus == null, () -> { focus = null; applyManual(); showPanel("dof"); });
    } else {
      TextView t = text("Esta lente não tem foco manual. Toque na imagem para focar.", 12, DIM); t.setPadding(dp(12), dp(10), 0, dp(6)); box.addView(t);
    }
    box.addView(rulerPanel(false, 0, 100, pf("blur", 0f) * 100, false,
        v -> v < 1 ? "Desfoque OFF" : "Desfoque " + String.format(Locale.US, "f/%.1f", 16 * Math.pow(1.2 / 16, v / 100)).replace('.', ','),
        new String[]{"OFF", "f/8", "f/4", "f/2", "f/1,2"}, new double[]{0, 27, 53, 80, 100},
        v -> { put("blur", (float) (v / 100)); applyBase(); }));
    LinearLayout row2 = presetRow(box);
    chipsOf(row2).addView(text("Área nítida  ", 12, DIM));
    String[] rn = {"Pequena", "Média", "Grande"}; float[] rv = {0.12f, 0.2f, 0.32f};
    float cr = pf("blurRadius", 0.2f);
    for (int i = 0; i < rn.length; i++) { final float r = rv[i]; addPreset(row2, rn[i], Math.abs(cr - r) < 0.02f, () -> { put("blurRadius", r); applyBase(); showPanel("dof"); }); }
    return box;
  }

  View focusPanel() {
    LinearLayout box;
    if (focus != null && minFocus > 0) {
      box = rulerPanel(false, 0, minFocus, focus, false, v -> v < 0.01 ? "∞" : String.format(Locale.US, "%.2fm", 1 / v).replace('.', ','),
          new String[]{"∞", "3m", "1m", "50cm"}, new double[]{0, 1 / 3.0, 1, 2},
          v -> { focus = (float) v; applyManual(); });
    } else {
      box = vbox();
      TextView t = text("Toque na imagem para focar. MF = foco manual.", 12, DIM); t.setPadding(dp(12), dp(10), 0, dp(6)); box.addView(t);
    }
    LinearLayout row = presetRow(box);
    addPreset(row, "AF", focus == null, () -> { focus = null; applyManual(); showPanel("focus"); });
    if (minFocus > 0) addPreset(row, "MF", focus != null, () -> { focus = lastFocus != null ? lastFocus : minFocus / 4; applyManual(); showPanel("focus"); });
    chipsOf(row).addView(text("   Desfoque de fundo:  ", 12, DIM));
    String[] names = {"Off", "f/4", "f/2.8", "f/1.8", "f/1.2"};
    float[] vals = {0f, 0.3f, 0.55f, 0.8f, 1f};
    float curB = pf("blur", 0f);
    for (int i = 0; i < names.length; i++) {
      final float bv = vals[i];
      addPreset(row, names[i], Math.abs(curB - bv) < 0.05f, () -> {
        put("blur", bv); applyBase(); showPanel("focus");
        if (bv > 0) toast("Toque na pessoa/objeto para escolher o que fica nítido.");
      });
    }
    if (curB > 0) {
      LinearLayout row2 = presetRow(box);
      chipsOf(row2).addView(text("Área nítida:  ", 12, DIM));
      String[] rn = {"Pequena", "Média", "Grande"}; float[] rv = {0.12f, 0.2f, 0.32f};
      float cr = pf("blurRadius", 0.2f);
      for (int i = 0; i < rn.length; i++) { final float r = rv[i]; addPreset(row2, rn[i], Math.abs(cr - r) < 0.02f, () -> { put("blurRadius", r); applyBase(); showPanel("focus"); }); }
    }
    return box;
  }

  View lutPanel() {
    LinearLayout box = vbox();
    box.addView(rulerPanel(false, 0, 100, pf("amt", 1f) * 100, false, v -> "Intensidade " + Math.round(v) + "%",
        new String[]{"0", "25", "50", "75", "100"}, new double[]{0, 25, 50, 75, 100},
        v -> { put("amt", (float) (v / 100)); applyLook(false); }));
    LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(dp(8), 0, dp(8), dp(10));
    Views.IconView imp = new Views.IconView(this, Views.IconView.IMPORT);
    imp.setOnClickListener(v -> pickLut());
    row.addView(imp, new LinearLayout.LayoutParams(dp(44), dp(56)));
    HorizontalScrollView hs = new HorizontalScrollView(this); hs.setHorizontalScrollBarEnabled(false);
    LinearLayout cards = new LinearLayout(this);
    hs.addView(cards);
    String lut = ps("lut", ""); int look = pi("look", 0); boolean on = pb("lookOn", true);
    for (int i = 0; i < LOOKS.length; i++) {
      final int ix = i;
      cards.addView(lutCard(LOOKS[i], LOOK_SW[i][0], LOOK_SW[i][1], on && lut.isEmpty() && look == i,
          () -> { put("look", ix); put("lut", ""); put("lookOn", true); applyLook(false); showPanel("lut"); }, null));
    }
    for (String n : lutNames()) {
      cards.addView(lutCard(n, 0xFF2A3348, 0xFF6C7FA8, on && n.equals(lut),
          () -> { put("lut", n); put("lookOn", true); applyLook(true); showPanel("lut"); },
          () -> confirmDeleteLut(n)));
    }
    TextView add = chip("+ Importar .cube", false); add.setOnClickListener(v -> pickLut());
    LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-2, -2); al.leftMargin = dp(4); al.gravity = Gravity.CENTER_VERTICAL;
    cards.addView(add, al);
    row.addView(hs, new LinearLayout.LayoutParams(0, -2, 1));
    TextView onb = text(on ? "ON" : "OFF", 13, Color.WHITE); onb.setTypeface(Typeface.DEFAULT_BOLD); onb.setGravity(Gravity.CENTER);
    onb.setBackground(round(on ? Views.BLUE : CHIP, 6)); onb.setPadding(dp(12), dp(14), dp(12), dp(14));
    onb.setOnClickListener(v -> { put("lookOn", !pb("lookOn", true)); applyLook(false); showPanel("lut"); });
    LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(-2, -2); ol.leftMargin = dp(6);
    row.addView(onb, ol);
    box.addView(row);
    TextView hint = text(pb("lutrec", true) ? "O look/LUT vai para a gravação. Segure uma LUT para excluir." : "O look/LUT aparece só na tela (gravação limpa).", 11, DIM);
    hint.setPadding(dp(12), 0, 0, dp(8));
    box.addView(hint);
    return box;
  }

  void confirmDeleteLut(String n) {
    new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Excluir a LUT " + n + "?")
        .setPositiveButton("Excluir", (d, w) -> { lutFile(n).delete(); if (n.equals(ps("lut", ""))) { put("lut", ""); applyLook(false); } showPanel("lut"); })
        .setNegativeButton("Cancelar", null).show();
  }

  View lutCard(String name, int c1, int c2, boolean on, Runnable click, Runnable longClick) {
    LinearLayout card = vbox(); card.setGravity(Gravity.CENTER_HORIZONTAL);
    View sw = new View(this);
    GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{c1, c2});
    g.setCornerRadius(dp(8));
    if (on) g.setStroke(dp(3), ACC);
    sw.setBackground(g);
    card.addView(sw, new LinearLayout.LayoutParams(dp(54), dp(40)));
    TextView t = text(name, 10, on ? ACC : INK); t.setSingleLine(true); t.setMaxWidth(dp(74)); t.setGravity(Gravity.CENTER);
    card.addView(t);
    card.setPadding(dp(4), 0, dp(4), 0);
    card.setOnClickListener(v -> click.run());
    if (longClick != null) card.setOnLongClickListener(v -> { longClick.run(); return true; });
    card.setLayoutParams(new LinearLayout.LayoutParams(dp(78), -2));
    return card;
  }

  View audioPanel() {
    LinearLayout box = vbox(); box.setPadding(dp(14), dp(10), dp(14), dp(12));
    TextView t = text("GANHO DE ÁUDIO", 11, INK); t.setTypeface(Typeface.DEFAULT_BOLD); box.addView(t);
    LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
    SeekBar s = new SeekBar(this); s.setMax(200);
    s.setProgress(Math.round(pf("gain", 1f) * 100));
    final TextView val = text(Math.round(pf("gain", 1f) * 100) + "%", 14, INK);
    s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      @Override public void onProgressChanged(SeekBar b, int p, boolean u) {
        if (!u) return;
        float g = Math.max(0.05f, p / 100f); put("gain", g); val.setText(p + "%");
        if (mic != null) { try { mic.setMicrophoneVolume(g); } catch (Throwable ignored) { } }
      }
      @Override public void onStartTrackingTouch(SeekBar b) { }
      @Override public void onStopTrackingTouch(SeekBar b) { }
    });
    row.addView(s, new LinearLayout.LayoutParams(0, dp(44), 1));
    row.addView(val);
    box.addView(row);
    LinearLayout r2 = presetRow(box);
    boolean muted = !pb("audio", true);
    addPreset(r2, muted ? "Microfone: desligado" : "Microfone: ligado", !muted, () -> {
      boolean on = !pb("audio", true); put("audio", on);
      if (mic != null) { try { if (on) mic.unMute(); else mic.mute(); } catch (Throwable ignored) { } }
      showPanel("audio");
    });
    addPreset(r2, pb("stereo", true) ? "Estéreo" : "Mono", false, () -> showPage(3));
    return box;
  }

  View guidesPanel() {
    LinearLayout box = vbox(); box.setPadding(0, dp(10), 0, 0);
    LinearLayout r1 = presetRow(box);
    String[] gn = {"Nenhuma", "2.39:1", "1.85:1", "16:9", "9:16", "4:5", "1:1"};
    float[] gv = {0f, 2.39f, 1.85f, 16f / 9, 9f / 16, 0.8f, 1f};
    float cur = pf("guide", 0f);
    for (int i = 0; i < gn.length; i++) { final float v = gv[i]; addPreset(r1, gn[i], Math.abs(cur - v) < 0.01f, () -> { put("guide", v); applyOverlayPrefs(); showPanel("guides"); }); }
    LinearLayout r2 = presetRow(box);
    int grid = pi("grid", 1);
    String[] gr = {"Sem grade", "Terços", "Terços + centro"};
    for (int i = 0; i < 3; i++) { final int g = i; addPreset(r2, gr[i], grid == g, () -> { put("grid", g); applyOverlayPrefs(); showPanel("guides"); }); }
    addPreset(r2, "Nível", pb("level", true), () -> { put("level", !pb("level", true)); applyOverlayPrefs(); showPanel("guides"); });
    addPreset(r2, "Área segura", pb("safe", false), () -> { put("safe", !pb("safe", false)); applyOverlayPrefs(); showPanel("guides"); });
    LinearLayout r3 = presetRow(box);
    addPreset(r3, "Zebra", pb("zebra", false), () -> { put("zebra", !pb("zebra", false)); applyAssist(); showPanel("guides"); });
    addPreset(r3, "Assistente de foco", pb("peak", false), () -> { put("peak", !pb("peak", false)); applyAssist(); showPanel("guides"); });
    addPreset(r3, "Cor falsa", pb("falsecolor", false), () -> { put("falsecolor", !pb("falsecolor", false)); applyAssist(); showPanel("guides"); });
    return box;
  }

  TextView infoText, liveStatusView;

  View infoPanel() {
    LinearLayout box = vbox(); box.setPadding(dp(14), dp(10), dp(14), dp(12));
    infoText = text("", 14, INK);
    infoText.setLineSpacing(dp(3), 1f);
    box.addView(infoText);
    updateInfoPanel();
    return box;
  }

  void updateInfoPanel() {
    if (infoText == null) return;
    long free = 0;
    try { File d = getExternalFilesDir(null); StatFs s = new StatFs((d != null ? d : getFilesDir()).getAbsolutePath()); free = s.getAvailableBytes(); } catch (Throwable ignored) { }
    long secs = free / Math.max(1, bitrate() / 8);
    int bat = -1; boolean charging = false;
    try {
      Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
      if (b != null) {
        int l = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), sc = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        bat = l * 100 / Math.max(1, sc);
        int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
      }
    } catch (Throwable ignored) { }
    String live = isLive() ? tStatus.getText().toString() : "Fora do ar";
    infoText.setText(String.format(Locale.US, "Tempo de gravação restante:  %s\nEspaço livre:  %.0f GB\nBateria:  %s%s\nQualidade:  %d Mb/s  ·  %s\nAo vivo:  %s",
        tc(secs * 1000, 1).substring(0, 8), free / 1e9, bat >= 0 ? bat + "%" : "—", charging ? " (carregando)" : "",
        bitrate() / 1_000_000, "h265".equals(ps("codec", "h264")) ? "HEVC (H.265)" : "H.264", live));
  }

  void applyOverlayPrefs() {
    overlay.grid = pi("grid", 1);
    overlay.guide = pf("guide", 0f);
    overlay.guideOpacity = pi("gop", 50) / 100f;
    overlay.safe = pb("safe", false);
    overlay.level = pb("level", true);
    overlay.invalidate();
    hist.setVisibility(pb("hist", true) ? View.VISIBLE : View.INVISIBLE);
    meter.setVisibility(pb("meters", true) ? View.VISIBLE : View.INVISIBLE);
  }

  // =====================================================================
  // MÍDIA
  // =====================================================================
  View buildMediaPage() {
    LinearLayout page = vbox(); page.setBackgroundColor(0xFF07090D);
    TextView h = text("Mídia", 26, INK); h.setTypeface(Typeface.DEFAULT_BOLD); h.setPadding(dp(16), dp(18), dp(16), dp(4));
    page.addView(h);
    TextView s = text("Vídeos salvos em Filmes/JDCamera. Toque para assistir, segure para compartilhar ou excluir.", 12, DIM);
    s.setPadding(dp(16), 0, dp(16), dp(10)); page.addView(s);
    ScrollView sv = new ScrollView(this);
    mediaGrid = vbox(); mediaGrid.setPadding(dp(10), 0, dp(10), dp(20));
    sv.addView(mediaGrid);
    page.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
    return page;
  }

  void loadMedia() {
    mediaGrid.removeAllViews();
    new Thread(() -> {
      final ArrayList<Object[]> items = new ArrayList<>();
      try {
        Uri col = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        String sel; String[] args;
        if (Build.VERSION.SDK_INT >= 29) { sel = MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?"; args = new String[]{"%JDCamera%"}; }
        else { sel = MediaStore.MediaColumns.DATA + " LIKE ?"; args = new String[]{"%/JDCamera/%"}; }
        try (Cursor c = getContentResolver().query(col, new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.Video.VideoColumns.DURATION, MediaStore.MediaColumns.SIZE}, sel, args, MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
          while (c != null && c.moveToNext()) {
            long id = c.getLong(0);
            Uri u = ContentUris.withAppendedId(col, id);
            Bitmap th = null;
            try {
              if (Build.VERSION.SDK_INT >= 29) th = getContentResolver().loadThumbnail(u, new Size(320, 320), null);
              else th = MediaStore.Video.Thumbnails.getThumbnail(getContentResolver(), id, MediaStore.Video.Thumbnails.MINI_KIND, null);
            } catch (Throwable ignored) { }
            items.add(new Object[]{u, c.getString(1), c.getLong(2), c.getLong(3), th});
          }
        }
      } catch (Throwable ignored) { }
      ui.post(() -> showMedia(items));
    }).start();
  }

  void showMedia(ArrayList<Object[]> items) {
    mediaGrid.removeAllViews();
    if (items.isEmpty()) {
      TextView t = text("Nenhum vídeo ainda.\nToque no botão vermelho para gravar.", 15, DIM);
      t.setGravity(Gravity.CENTER); t.setPadding(0, dp(80), 0, 0);
      mediaGrid.addView(t, new LinearLayout.LayoutParams(-1, -2));
      return;
    }
    LinearLayout row = null;
    for (int i = 0; i < items.size(); i++) {
      if (i % 2 == 0) { row = new LinearLayout(this); mediaGrid.addView(row); }
      final Object[] it = items.get(i);
      final Uri u = (Uri) it[0];
      LinearLayout card = vbox(); card.setBackground(round(CARD, 12)); card.setPadding(dp(6), dp(6), dp(6), dp(8));
      FrameLayout thumbBox = new FrameLayout(this);
      ImageView iv = new ImageView(this); iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
      iv.setBackground(round(0xFF000000, 8)); iv.setClipToOutline(true);
      if (it[4] != null) iv.setImageBitmap((Bitmap) it[4]);
      thumbBox.addView(iv, new FrameLayout.LayoutParams(-1, dp(110)));
      long dur = (Long) it[2] / 1000;
      TextView d = text(String.format(Locale.US, "%d:%02d", dur / 60, dur % 60), 11, Color.WHITE);
      d.setBackground(round(0xAA000000, 4)); d.setPadding(dp(5), dp(1), dp(5), dp(1));
      FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.BOTTOM); dl.setMargins(0, 0, dp(6), dp(6));
      thumbBox.addView(d, dl);
      card.addView(thumbBox);
      TextView n = text((String) it[1], 11, INK); n.setSingleLine(true); n.setPadding(dp(2), dp(6), dp(2), 0);
      card.addView(n);
      TextView sz = text(String.format(Locale.US, "%.1f MB", (Long) it[3] / 1e6), 10, DIM); sz.setPadding(dp(2), 0, 0, 0);
      card.addView(sz);
      card.setOnClickListener(v -> {
        Intent in = new Intent(Intent.ACTION_VIEW); in.setDataAndType(u, "video/*"); in.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(in); } catch (Throwable e) { toast("Nenhum player encontrado."); }
      });
      card.setOnLongClickListener(v -> { mediaOptions(u, (String) it[1]); return true; });
      LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, -2, 1); cl.setMargins(dp(5), dp(5), dp(5), dp(5));
      row.addView(card, cl);
    }
    if (items.size() % 2 == 1 && row != null) row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
  }

  void mediaOptions(Uri u, String name) {
    new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(name)
        .setItems(new String[]{"Compartilhar", "Excluir"}, (dlg, w) -> {
          if (w == 0) {
            Intent s = new Intent(Intent.ACTION_SEND); s.setType("video/mp4"); s.putExtra(Intent.EXTRA_STREAM, u); s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(s, "Compartilhar vídeo"));
          } else {
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Excluir este vídeo?").setMessage("Não dá para desfazer.")
                .setPositiveButton("Excluir", (a, b2) -> {
                  try { getContentResolver().delete(u, null, null); } catch (Throwable e) { toast("Não consegui excluir: apague pela Galeria."); }
                  loadMedia();
                })
                .setNegativeButton("Cancelar", null).show();
          }
        }).show();
  }

  // =====================================================================
  // AO VIVO (página)
  // =====================================================================
  View buildLivePage() {
    ScrollView sv = new ScrollView(this); sv.setBackgroundColor(0xFF07090D);
    liveBody = vbox(); liveBody.setPadding(dp(16), dp(18), dp(16), dp(30));
    sv.addView(liveBody);
    return sv;
  }

  void buildLive() {
    liveBody.removeAllViews();
    boolean live = isLive();
    TextView h = text("Estúdio ao vivo", 26, INK); h.setTypeface(Typeface.DEFAULT_BOLD); liveBody.addView(h);
    TextView s = text("Direto do celular para várias redes ao mesmo tempo. Cada rede extra usa mais internet.", 12, DIM);
    s.setPadding(0, dp(4), 0, dp(10)); liveBody.addView(s);
    liveStatusView = text(live ? tStatus.getText().toString() : "Fora do ar", 14, live ? OK : DIM);
    liveStatusView.setBackground(round(CARD, 10)); liveStatusView.setPadding(dp(12), dp(10), dp(12), dp(10));
    liveBody.addView(liveStatusView, new LinearLayout.LayoutParams(-1, -2));

    sectionTitle(liveBody, "Qualidade da live");
    TextView rl = text("Resolução", 12, DIM); rl.setPadding(dp(2), 0, 0, dp(6)); liveBody.addView(rl);
    LinearLayout rq = new LinearLayout(this);
    int curRes = pi("liveres", 1080);
    int[] rv = {720, 1080, 1440, 2160};
    String[] rn = {"720p HD", "1080p Full HD", "1440p 2K", "4K"};
    for (int i = 0; i < rv.length; i++) {
      final int v = rv[i];
      TextView c = chip(rn[i], v == curRes);
      c.setOnClickListener(x -> {
        if (isLive()) { toast("Encerre a live para mudar."); return; }
        put("liveres", v);
        if (v > 1080) toast("2K e 4K: só o YouTube recebe. Precisa de internet boa (Wi-Fi ou 5G forte).");
        buildLive();
      });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.rightMargin = dp(6); rq.addView(c, lp);
    }
    HorizontalScrollView hr = new HorizontalScrollView(this); hr.addView(rq); liveBody.addView(hr);
    TextView bl = text("Taxa de bits", 12, DIM); bl.setPadding(dp(2), dp(10), 0, dp(6)); liveBody.addView(bl);
    LinearLayout q = new LinearLayout(this);
    int cur = pi("livebr", 0);
    for (int v : new int[]{0, 4, 6, 8, 12, 16, 25, 35}) {
      TextView c = chip(v == 0 ? "Auto (recomendado)" : v + " Mb/s", v == cur);
      c.setOnClickListener(x -> { if (isLive()) { toast("Encerre a live para mudar."); return; } put("livebr", v); buildLive(); });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.rightMargin = dp(6); q.addView(c, lp);
    }
    HorizontalScrollView hq = new HorizontalScrollView(this); hq.addView(q); liveBody.addView(hq);
    TextView tip = text("Alta qualidade: 1080p com Auto já fica nítido no YouTube, Facebook, Instagram e TikTok. 2K/4K só no YouTube e com internet rápida. A live sai em H.264.", 11, DIM);
    tip.setPadding(0, dp(6), 0, 0); liveBody.addView(tip);

    sectionTitle(liveBody, "Onde você quer transmitir?");
    // blocos das plataformas, como no Prism Live: toque para escolher, depois é só colar a chave
    android.widget.GridLayout grid = new android.widget.GridLayout(this); grid.setColumnCount(3);
    int tileW = (getResources().getDisplayMetrics().widthPixels - dp(32) - dp(24)) / 3;
    for (int i = 0; i < DESTS.length; i++) {
      final int ix = i;
      boolean on = pb("d" + i + "on", false);
      LinearLayout tile = vbox(); tile.setGravity(Gravity.CENTER); tile.setPadding(dp(6), dp(12), dp(6), dp(12));
      GradientDrawable tg2 = round(DEST_COLORS[i], 14);
      if (on) tg2.setStroke(dp(3), Color.WHITE);
      tile.setBackground(tg2);
      tile.setAlpha(on ? 1f : 0.55f);
      TextView ic = text(DEST_ICONS[i], 22, Color.WHITE); ic.setGravity(Gravity.CENTER); ic.setTypeface(Typeface.DEFAULT_BOLD);
      tile.addView(ic);
      TextView nm = text(DESTS[i][0] + (on ? "  ✓" : ""), 12, Color.WHITE); nm.setGravity(Gravity.CENTER); nm.setTypeface(Typeface.DEFAULT_BOLD);
      tile.addView(nm);
      if (destActive[i]) { TextView st = text(destState[i], 10, Color.WHITE); st.setGravity(Gravity.CENTER); tile.addView(st); }
      tile.setOnClickListener(v -> { if (isLive()) { toast("Encerre a live para mudar as plataformas."); return; } put("d" + ix + "on", !pb("d" + ix + "on", false)); buildLive(); });
      android.widget.GridLayout.LayoutParams glp = new android.widget.GridLayout.LayoutParams();
      glp.width = tileW; glp.setMargins(dp(4), dp(4), dp(4), dp(4));
      grid.addView(tile, glp);
    }
    liveBody.addView(grid);
    for (int i = 0; i < DESTS.length; i++) {
      if (!pb("d" + i + "on", false)) continue;
      final int ix = i;
      boolean needsServer = i >= 2;   // Instagram, TikTok, Kwai e Outro dão um servidor próprio a cada live
      LinearLayout card = vbox(); card.setBackground(round(CARD, 12)); card.setPadding(dp(14), dp(10), dp(14), dp(12));
      LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2); cl.topMargin = dp(10);
      liveBody.addView(card, cl);
      TextView tt = text(DEST_ICONS[i] + "  " + DESTS[i][0] + (destActive[i] ? "   •  " + destState[i] : ""), 16, INK); tt.setTypeface(Typeface.DEFAULT_BOLD);
      card.addView(tt);
      final EditText key = field("Cole aqui a chave de transmissão", ps("d" + i + "key", ""), true);
      key.setEnabled(!live);
      key.addTextChangedListener(watcher(x -> put("d" + ix + "key", x)));
      LinearLayout kr = new LinearLayout(this); kr.setGravity(Gravity.CENTER_VERTICAL);
      kr.addView(key, new LinearLayout.LayoutParams(0, -2, 1));
      TextView paste = chip("Colar", false);
      paste.setOnClickListener(v -> {
        try {
          android.content.ClipboardManager cb = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
          CharSequence t = cb.getPrimaryClip() != null && cb.getPrimaryClip().getItemCount() > 0 ? cb.getPrimaryClip().getItemAt(0).coerceToText(this) : "";
          if (t == null || t.toString().trim().isEmpty()) { toast("Copie a chave na plataforma primeiro."); return; }
          String k = t.toString().trim();
          if (k.startsWith("rtmp") && ix >= 2) {   // colou o link completo: separa servidor e chave
            int cut = k.lastIndexOf('/');
            if (cut > 8) { put("d" + ix + "url", k.substring(0, cut)); k = k.substring(cut + 1); }
          }
          key.setText(k.replaceAll("\\s+", ""));
          toast("Chave colada.");
        } catch (Throwable e) { toast("Não consegui colar."); }
      });
      kr.addView(paste);
      TextView eye = chip("Ver", false);
      eye.setOnClickListener(v -> {
        boolean hidden = (key.getInputType() & InputType.TYPE_MASK_VARIATION) == InputType.TYPE_TEXT_VARIATION_PASSWORD;
        key.setInputType(InputType.TYPE_CLASS_TEXT | (hidden ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD : InputType.TYPE_TEXT_VARIATION_PASSWORD));
        key.setSelection(key.getText().length());
      });
      LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(-2, -2); el.leftMargin = dp(6);
      kr.addView(eye, el);
      card.addView(kr);
      if (needsServer) {
        final EditText url = field("URL do servidor (rtmp:// ou rtmps://)", ps("d" + i + "url", DESTS[i][1]), false);
        url.setEnabled(!live);
        url.addTextChangedListener(watcher(x -> put("d" + ix + "url", x)));
        card.addView(url);
      } else {
        TextView auto = text("Servidor: automático ✓", 11, OK); auto.setPadding(0, dp(4), 0, 0); card.addView(auto);
      }
      TextView help = text(DESTS[i][2], 11, DIM); help.setPadding(0, dp(4), 0, 0); card.addView(help);
    }
    TextView go = text(live ? "ENCERRAR TRANSMISSÃO" : "INICIAR TRANSMISSÃO", 16, Color.WHITE);
    go.setTypeface(Typeface.DEFAULT_BOLD); go.setGravity(Gravity.CENTER);
    go.setBackground(round(live ? 0xFF3A3F4B : REC, 14)); go.setPadding(0, dp(16), 0, dp(16));
    go.setOnClickListener(v -> {
      if (isLive()) new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Encerrar a transmissão?")
          .setPositiveButton("Encerrar", (d, w) -> stopLive()).setNegativeButton("Continuar no ar", null).show();
      else { startLive(); showPage(0); }
    });
    LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-1, -2); gl.topMargin = dp(18);
    liveBody.addView(go, gl);
    TextView note = text("As chaves ficam salvas só neste celular. Instagram e TikTok trocam a chave a cada live.", 11, DIM);
    note.setPadding(0, dp(10), 0, 0); liveBody.addView(note);

    LinearLayout studioBox = vbox();
    liveBody.addView(studioBox, new LinearLayout.LayoutParams(-1, -2));
    studio.build(studioBox);
  }

  interface Str { void s(String v); }

  TextWatcher watcher(Str s) {
    return new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence a, int b, int c, int d) { }
      @Override public void onTextChanged(CharSequence a, int b, int c, int d) { }
      @Override public void afterTextChanged(Editable e) { s.s(e.toString().trim()); }
    };
  }

  EditText field(String hint, String value, boolean secret) {
    EditText e = new EditText(this);
    e.setHint(hint); e.setText(value); e.setSingleLine(true);
    e.setTextColor(INK); e.setHintTextColor(0xFF5D6577); e.setTextSize(15);
    e.setInputType(secret ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD)
        : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI));
    return e;
  }

  void sectionTitle(LinearLayout p, String t) {
    TextView v = text(t, 15, INK); v.setTypeface(Typeface.DEFAULT_BOLD); v.setPadding(dp(2), dp(20), 0, dp(8));
    p.addView(v);
  }

  // =====================================================================
  // CONFIGURAÇÕES
  // =====================================================================
  View buildSettingsPage() {
    LinearLayout page = vbox(); page.setBackgroundColor(0xFF07090D);
    LinearLayout head = new LinearLayout(this); head.setGravity(Gravity.CENTER_VERTICAL); head.setPadding(dp(16), dp(14), dp(16), dp(8));
    ImageView logo = new ImageView(this); logo.setImageResource(R.drawable.jd_logo_dark); logo.setAdjustViewBounds(true);
    head.addView(logo, new LinearLayout.LayoutParams(dp(64), dp(40)));
    TextView h = text("Configurações", 26, INK); h.setTypeface(Typeface.DEFAULT_BOLD); h.setPadding(dp(12), 0, 0, 0);
    head.addView(h);
    page.addView(head);
    EditText search = new EditText(this);
    search.setHint("Busca"); search.setSingleLine(true); search.setTextColor(INK); search.setHintTextColor(0xFF5D6577);
    search.setBackground(round(CARD, 10)); search.setPadding(dp(14), dp(10), dp(14), dp(10));
    search.addTextChangedListener(watcher(this::buildSettings));
    LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2); sl.setMargins(dp(14), 0, dp(14), dp(6));
    page.addView(search, sl);
    ScrollView sv = new ScrollView(this);
    settingsList = vbox(); settingsList.setPadding(dp(14), 0, dp(14), dp(30));
    sv.addView(settingsList);
    page.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
    return page;
  }

  // tipo: t = liga/desliga, c = escolha, a = ação
  static final Object[][] SETTINGS = {
      {"Gravação", null},
      {"c", "codec", "Codec", new String[]{"h264", "h265"}, new String[]{"H.264", "HEVC (H.265)"}, "h264", true},
      {"c", "res", "Resolução", new Integer[]{720, 1080, 2160}, new String[]{"HD 720p", "Full HD 1080p", "4K 2160p"}, 1080, true},
      {"c", "fps", "Quadros por segundo", new Integer[]{24, 25, 30, 50, 60}, new String[]{"24", "25", "30", "50", "60"}, 30, true},
      {"c", "q", "Taxa de bits", new Integer[]{0, 1, 2, 3}, new String[]{"Máxima", "Alta", "Média", "Baixa"}, 1, true},
      {"t", "vert", "Vídeo vertical (9:16)", true, true},
      {"c", "cspace", "Espaço de cor", new Integer[]{0, 1, 2}, new String[]{"Rec.709 (padrão)", "BT.2020 HLG (curva HDR)", "C-Log (log para colorir)"}, 0, false},
      {"t", "tl", "Gravação de time-lapse", false, false},
      {"c", "tli", "Time-lapse: captar 1 quadro a cada", new Integer[]{0, 1, 2, 3, 4, 5, 6}, new String[]{"0,5 s", "1 s", "2 s", "5 s", "10 s", "30 s", "1 min"}, 1, false},
      {"t", "volrec", "Usar botão de volume para gravar", true, false},
      {"Rastreamento de rosto", null},
      {"c", "ftframe", "Enquadramento", new Integer[]{0, 1, 2, 3}, FaceTrack.FRAME_NAMES, 1, false},
      {"c", "ftspeed", "Velocidade do zoom", new Integer[]{0, 1, 2}, FaceTrack.SPEED_NAMES, 1, false},
      {"c", "ftmax", "Zoom máximo do rastreamento", new Integer[]{2, 3, 4, 6, 10}, new String[]{"2x", "3x", "4x", "6x", "10x"}, 4, false},
      {"t", "volface", "Volume − liga/desliga o rastreamento (Volume + continua gravando)", false, false},
      {"t", "dim", "Deslizar na tela reduz o brilho ao gravar", true, false},
      {"t", "wblock", "Travar balanço de branco ao gravar", true, false},
      {"c", "tcmode", "Exibição do código de tempo", new String[]{"rec", "clock"}, new String[]{"Tempo de gravação", "Hora do dia"}, "rec", false},
      {"Imagem e câmera", null},
      {"c", "profile", "Perfil de cor", new Integer[]{0, 1, 2}, new String[]{"Natural (sem saturar)", "Flat (para colorir)", "Vivo"}, 0, false},
      {"c", "nr", "Redução de ruído", new Integer[]{2, 1, 0}, new String[]{"Alta qualidade", "Rápida", "Desligada"}, 2, false},
      {"c", "edge", "Nitidez", new Integer[]{0, 1, 2}, new String[]{"Natural (sem exagero)", "Média", "Alta"}, 1, false},
      {"c", "stab", "Estabilização", new Integer[]{0, 1, 2}, new String[]{"Desligada", "Óptica (OIS)", "Óptica + digital (máxima)"}, 2, false},
      {"t", "distort", "Correção de distorção da lente", true, false},
      {"t", "sh180", "Obturador fixo em 180° (1/120 a 60 fps) com ISO automático", true, false},
      {"c", "shmode", "Medida do obturador", new String[]{"speed", "angle"}, new String[]{"Velocidade (1/50)", "Ângulo (180°)"}, "speed", false},
      {"c", "flicker", "Anti-cintilação (luzes piscando)", new Integer[]{0, 1, 2, 3}, new String[]{"Automático", "50 Hz", "60 Hz (Brasil)", "Desligado"}, 0, false},
      {"LUT e look", null},
      {"t", "lutrec", "Aplicar LUT/look na gravação (desligado = só na tela)", true, true},
      {"a", "lutimport", "Instalar LUT (.cube)"},
      {"Áudio", null},
      {"t", "audio", "Gravar áudio", true, false},
      {"c", "stereo", "Canais", new Boolean[]{true, false}, new String[]{"Estéreo", "Mono"}, true, true},
      {"c", "sr", "Taxa de amostra", new Integer[]{44100, 48000}, new String[]{"44,1 kHz", "48 kHz"}, 48000, true},
      {"t", "anr", "Redução de ruído do microfone", false, true},
      {"Monitoramento", null},
      {"t", "hist", "Exibir histograma", true, false},
      {"t", "meters", "Exibir medidores de áudio", true, false},
      {"c", "grid", "Grade", new Integer[]{0, 1, 2}, new String[]{"Desligada", "Terços", "Terços + centro"}, 1, false},
      {"c", "gop", "Opacidade fora da guia", new Integer[]{25, 50, 75, 100}, new String[]{"25%", "50%", "75%", "100%"}, 50, false},
      {"t", "safe", "Guia de área segura", false, false},
      {"t", "level", "Nível do horizonte", true, false},
      {"t", "zebra", "Zebra (áreas estouradas)", false, false},
      {"c", "zl", "Nível da zebra", new Integer[]{80, 90, 95, 100}, new String[]{"80%", "90%", "95%", "100%"}, 95, false},
      {"t", "peak", "Assistente de foco (bordas coloridas)", false, false},
      {"c", "pc", "Cor do assistente de foco", new Integer[]{0, 1, 2, 3, 4}, new String[]{"Vermelho", "Verde", "Azul", "Branco", "Amarelo"}, 0, false},
      {"t", "falsecolor", "Cor falsa (exposição)", false, false},
      {"t", "livestatus", "Exibir status da transmissão", true, false},
      {"t", "hdmi", "Saída HDMI limpa (só a imagem na TV/monitor/placa de captura)", true, false},
      {"Sobre", null},
      {"a", "about", "JDCamera 2.0"},
  };

  void buildSettings(String q) {
    if (settingsList == null) return;
    settingsList.removeAllViews();
    final String query = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
    LinearLayout group = null; String pendingTitle = null;
    for (Object[] s : SETTINGS) {
      if (s[1] == null) { pendingTitle = (String) s[0]; group = null; continue; }
      final String type = (String) s[0], key = (String) s[1], label = (String) s[2];
      if (!query.isEmpty() && !label.toLowerCase(Locale.ROOT).contains(query)) continue;
      if (group == null) {
        sectionTitle(settingsList, pendingTitle);
        group = vbox(); group.setBackground(round(CARD, 12));
        settingsList.addView(group, new LinearLayout.LayoutParams(-1, -2));
      } else {
        View line = new View(this); line.setBackgroundColor(LINE);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, 1); ll.leftMargin = dp(14);
        group.addView(line, ll);
      }
      LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
      row.setPadding(dp(14), dp(12), dp(10), dp(12)); row.setMinimumHeight(dp(52));
      TextView l = text(label, 14, INK);
      row.addView(l, new LinearLayout.LayoutParams(0, -2, 1));
      if ("t".equals(type)) {
        final boolean def = (Boolean) s[3];
        final boolean restart = (Boolean) s[4];
        Switch sw = new Switch(this);
        sw.setChecked(pb(key, def));
        sw.setOnCheckedChangeListener((v, on) -> { put(key, on); onSettingChanged(key, restart); });
        row.addView(sw);
      } else if ("c".equals(type)) {
        final Object[] vals = (Object[]) s[3]; final String[] names = (String[]) s[4]; final Object def = s[5];
        final boolean restart = (Boolean) s[6];
        int idx = indexOfPref(key, vals, def);
        TextView v = text(idx >= 0 ? names[idx] + "  ›" : "›", 13, DIM);
        row.addView(v);
        row.setOnClickListener(x -> new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(label)
            .setSingleChoiceItems(names, indexOfPref(key, vals, def), (d, w) -> {
              if (restart && stream != null && (stream.isRecording() || isLive())) { toast("Pare a gravação/live para mudar isso."); d.dismiss(); return; }
              put(key, vals[w]); d.dismiss(); onSettingChanged(key, restart); buildSettings(q);
            }).show());
      } else {
        TextView v = text("›", 16, DIM); row.addView(v);
        row.setOnClickListener(x -> {
          if ("lutimport".equals(key)) pickLut();
          else toast("JDCamera 2.0 — câmera de cinema para Android.");
        });
      }
      group.addView(row);
      if ("lutimport".equals(key)) {
        for (String n : lutNames()) {
          View line = new View(this); line.setBackgroundColor(LINE);
          LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, 1); ll.leftMargin = dp(14);
          group.addView(line, ll);
          LinearLayout lr = new LinearLayout(this); lr.setGravity(Gravity.CENTER_VERTICAL); lr.setPadding(dp(14), dp(8), dp(10), dp(8));
          lr.addView(text("LUT · " + n, 13, INK), new LinearLayout.LayoutParams(0, -2, 1));
          TextView del = chip("Excluir", false);
          del.setOnClickListener(x -> { lutFile(n).delete(); if (n.equals(ps("lut", ""))) { put("lut", ""); applyLook(false); } buildSettings(q); });
          lr.addView(del);
          group.addView(lr);
        }
      }
    }
  }

  int indexOfPref(String key, Object[] vals, Object def) {
    Object cur;
    if (def instanceof Integer) cur = pi(key, (Integer) def);
    else if (def instanceof Boolean) cur = pb(key, (Boolean) def);
    else cur = ps(key, (String) def);
    for (int i = 0; i < vals.length; i++) if (vals[i].equals(cur)) return i;
    return -1;
  }

  void onSettingChanged(String key, boolean restart) {
    switch (key) {
      case "lutrec": if (lookFilter != null) { try { lookFilter.setRenderMode(pb("lutrec", true) ? RenderMode.ALL : RenderMode.PREVIEW); } catch (Throwable ignored) { } } break;
      case "hist": if (!pb("hist", true)) hist.setData(new int[3][64]); break;
      case "sh180": if (pb("sh180", true)) apply180(); else { shutterNs = null; autoIso = 0; } break;
      case "audio": if (mic != null) { try { if (pb("audio", true)) mic.unMute(); else mic.mute(); } catch (Throwable ignored) { } }
        stopAudioMonitor(); startAudioMonitor(); break;
      case "stereo": case "sr": stopAudioMonitor(); ui.postDelayed(this::startAudioMonitor, 1500); break;
      case "profile": case "cspace": applyBase(); break;
      case "tl": toast(pb("tl", false) ? "Time-lapse ligado: o botão REC grava em time-lapse" : "Time-lapse desligado"); break;
      case "zebra": case "zl": case "peak": case "pc": case "falsecolor": applyAssist(); break;
      case "livestatus": updateLiveStatus(); break;
      case "hdmi": hdmi.check(); break;
      default: break;
    }
    applyOverlayPrefs();
    if (restart) {
      if (stream != null && stream.isRecording()) toast("Pare a gravação para mudar isso.");
      else if (isLive() && "vert".equals(key)) relaunchLive();
      else if (isLive()) toast("Vale depois que encerrar a live.");
      else if ("vert".equals(key)) { applyOrientation(); ui.postDelayed(this::restartCamera, 700); }   // gira a tela primeiro, depois liga a câmera
      else restartCamera();
      if ("vert".equals(key)) toast(vert() ? "Vertical 9:16 — celular em pé (Instagram, TikTok, Kwai)." : "Horizontal 16:9 — vire o celular de lado (YouTube).");
    } else applyManual();
    updateTop(); updateParams();
  }

  // =====================================================================
  // UTILITÁRIOS DE INTERFACE
  // =====================================================================
  LinearLayout vbox() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }

  TextView text(String s, int sp, int color) {
    TextView t = new TextView(this);
    t.setText(s); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); t.setTextColor(color);
    return t;
  }

  TextView chip(String s, boolean on) {
    TextView t = text(s, 13, INK);
    t.setGravity(Gravity.CENTER);
    t.setPadding(dp(12), dp(8), dp(12), dp(8));
    t.setMinHeight(dp(38));
    t.setBackground(round(on ? Views.BLUE : CHIP, 8));
    t.setTextColor(on ? Color.WHITE : INK);
    t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    return t;
  }

  GradientDrawable round(int color, int radiusDp) {
    GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(radiusDp)); return g;
  }

  int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

  void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

  // ---------- nível do horizonte ----------
  @Override public void onSensorChanged(SensorEvent e) {
    float x = e.values[0], y = e.values[1];
    float r = (float) Math.toDegrees(Math.atan2(x, y));
    if (!vert()) r = r > 0 ? r - 90 : r + 90;
    roll = roll * 0.8f + r * 0.2f;
    if (overlay != null && overlay.level) { overlay.roll = -roll; overlay.invalidate(); }
  }
  @Override public void onAccuracyChanged(Sensor s, int a) { }

  @Override protected void onResume() {
    super.onResume();
    try {
      SensorManager sm = (SensorManager) getSystemService(SENSOR_SERVICE);
      Sensor g = sm.getDefaultSensor(Sensor.TYPE_GRAVITY);
      if (g == null) g = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
      if (g != null) sm.registerListener(this, g, SensorManager.SENSOR_DELAY_UI);
    } catch (Throwable ignored) { }
    if (stream != null && surfaceReady) ui.postDelayed(this::startAudioMonitor, 600);
    hdmi.start();
  }

  @Override protected void onPause() {
    super.onPause();
    if (tlRunning) toggleTimelapse();
    stopAudioMonitor();
    hdmi.stop();
    try { ((SensorManager) getSystemService(SENSOR_SERVICE)).unregisterListener(this); } catch (Throwable ignored) { }
  }

  // ---------- ciclo de vida ----------
  @Override public void surfaceCreated(SurfaceHolder h) { surfaceReady = true; startPreview(); }

  @Override public void surfaceChanged(SurfaceHolder h, int format, int w, int hh) {
    if (stream != null) { try { stream.getGlInterface().setPreviewResolution(w, hh); } catch (Throwable ignored) { } }
  }

  @Override public void surfaceDestroyed(SurfaceHolder h) {
    surfaceReady = false;
    if (stream != null && stream.isOnPreview()) { try { stream.stopPreview(); } catch (Throwable ignored) { } }
  }

  @Override public void onBackPressed() {
    if (page != 0) { showPage(0); return; }
    if (openPanel != null) { closePanel(); return; }
    super.onBackPressed();
  }

  @Override protected void onDestroy() {
    ui.removeCallbacksAndMessages(null);
    if (stream != null) {
      try { if (stream.isRecording()) { stream.stopRecord(); final String p = recPath; new Thread(() -> saveToGallery(p)).start(); } } catch (Throwable ignored) { }
      try { stopLive(); } catch (Throwable ignored) { }
      try { stream.release(); } catch (Throwable ignored) { }
    }
    super.onDestroy();
  }
}
