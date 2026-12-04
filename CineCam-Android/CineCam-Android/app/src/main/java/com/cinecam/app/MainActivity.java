package com.cinecam.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.Range;
import android.util.Size;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.pedro.common.ConnectChecker;
import com.pedro.encoder.input.gl.render.filters.CineFilterRender;
import com.pedro.encoder.input.sources.video.Camera2Source;
import com.pedro.library.base.recording.RecordController;
import com.pedro.library.multiple.MultiStream;
import com.pedro.library.multiple.MultiType;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

import kotlin.Unit;

public class MainActivity extends Activity implements SurfaceHolder.Callback {

  // ---------- constantes ----------
  static final int ACC = 0xFFFFB020, REC = 0xFFFF2D2D, OK = 0xFF3DDC84, BAR = 0xCC121214,
      CHIP = 0xFF26262B, DIM = 0xFF9A9AA2, WHITE = 0xFFF2F2F2;
  static final String[] LOOKS = {"Natural", "Cinema", "Filme quente", "Preto e branco", "Noite fria",
      "Log (flat)", "Vibrante", "Bleach bypass"};
  static final String[][] DESTS = {
      {"YouTube", "rtmp://a.rtmp.youtube.com/live2", "YouTube Studio → Criar → Transmitir ao vivo → copie a Chave da transmissão."},
      {"Facebook", "rtmps://live-api-s.facebook.com:443/rtmp/", "Facebook → Vídeo ao vivo → Usar chave de transmissão."},
      {"Instagram", "", "No computador: instagram.com → Criar → Vídeo ao vivo. Copie URL e chave (muda a cada live). Precisa de conta profissional."},
      {"TikTok", "", "TikTok LIVE Center / Transmitir pelo PC. Só contas liberadas. A chave muda a cada live."},
      {"Kwai", "", "Só se o Kwai liberar servidor e chave RTMP para sua conta."},
      {"Outro (RTMP)", "", "Qualquer plataforma que dê URL do servidor e chave."}};
  static final int[] AWB_MODES = {CaptureRequest.CONTROL_AWB_MODE_AUTO, CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT,
      CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT, CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT,
      CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT, CaptureRequest.CONTROL_AWB_MODE_SHADE};
  static final String[] AWB_NAMES = {"AUTO", "2800K Lâmpada", "4000K Fluorescente", "5600K Sol", "6500K Nublado", "7500K Sombra"};
  static final String[] AWB_SHORT = {"AUTO", "2800K", "4000K", "5600K", "6500K", "7500K"};
  static final int REQ_PERM = 1, REQ_LUT = 2;

  // ---------- estado ----------
  SharedPreferences sp;
  MultiStream stream;
  Camera2Source cam;
  CineFilterRender filter;
  final Handler ui = new Handler(Looper.getMainLooper());
  boolean surfaceReady = false;

  int res, fps, br;
  boolean vert, gridOn, stab;
  int look; String lutName; float amt;

  Long shutterNs = null; Integer iso = null; int ev = 0; int awbIdx = 0; Float focus = null; float zoom = 1f;
  volatile Long lastExp = null; volatile Integer lastIso = null;
  Range<Long> expRange; Range<Integer> isoRange; Range<Integer> evRange; float minFocus = 0f;
  Range<Float> zoomRange; boolean manualSensor = false; boolean torch = false;

  boolean recording = false; long recStart = 0; String recPath;
  final boolean[] destActive = new boolean[DESTS.length];
  final String[] destState = new String[DESTS.length];
  long liveStart = 0; long liveBitrate = 0;

  // ---------- views ----------
  FrameLayout root;
  SurfaceView surface;
  GridView grid;
  TextView tFormat, tLook, tClock, tLive, tStatus, bRec, bLive, bTorch;
  LinearLayout items, panel, pChips;
  HorizontalScrollView pChipsScroll;
  TextView pTitle, pValue, pAuto;
  SeekBar pSeek;
  LinearLayout pSeekRow;
  String sel = null;
  SeekFn seekFn = null;

  interface SeekFn { void set(int pos); }

  // =====================================================================
  @Override
  protected void onCreate(Bundle b) {
    super.onCreate(b);
    requestWindowFeature(Window.FEATURE_NO_TITLE);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
    sp = getSharedPreferences("cine", MODE_PRIVATE);
    res = sp.getInt("res", 1080); fps = sp.getInt("fps", 30); br = sp.getInt("br", 8);
    vert = sp.getBoolean("vert", false); gridOn = sp.getBoolean("grid", true); stab = sp.getBoolean("stab", false);
    look = sp.getInt("look", 0); lutName = sp.getString("lut", ""); amt = sp.getFloat("amt", 1f);
    Arrays.fill(destState, "");
    buildUi();
    hideBars();
    if (hasPerms()) init();
    else requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, REQ_PERM);
    ui.post(ticker);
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
      else {
        tStatus.setText("O CineCam precisa da câmera e do microfone. Libere em Configurações do Android → Apps → CineCam → Permissões.");
        tStatus.setVisibility(View.VISIBLE);
      }
    }
  }

  void init() {
    if (stream != null) return;
    ConnectChecker[] checkers = new ConnectChecker[DESTS.length];
    for (int i = 0; i < DESTS.length; i++) checkers[i] = new DestChecker(i);
    stream = new MultiStream(this, checkers, null, null, null);
    cam = (Camera2Source) stream.getVideoSource();
    try { stream.getGlInterface().setAutoHandleOrientation(true); } catch (Throwable ignored) { }
    for (int i = 0; i < DESTS.length; i++) {
      try { stream.getStreamClient(MultiType.RTMP, i).setReTries(10); } catch (Throwable ignored) { }
    }
    try {
      cam.setCustomOnCaptureCompletedCallback((session, request, result) -> {
        Long e = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
        Integer s = result.get(CaptureResult.SENSOR_SENSITIVITY);
        if (e != null) lastExp = e;
        if (s != null) lastIso = s;
        return Unit.INSTANCE;
      });
    } catch (Throwable ignored) { }
    prepare();
    if (surfaceReady) startPreview();
  }

  int[] size() {
    int h = res, w = res == 720 ? 1280 : res == 2160 ? 3840 : 1920;
    return new int[]{w, h};
  }

  void prepare() {
    int[] s = size();
    boolean ok = tryPrepare(s[0], s[1], fps);
    if (!ok && fps > 30) {
      toast("Este celular não aceitou " + fps + " fps em " + res + "p. Usando 30 fps.");
      fps = 30; sp.edit().putInt("fps", 30).apply();
      ok = tryPrepare(s[0], s[1], fps);
    }
    if (!ok && res > 1080) {
      toast("4K não suportado aqui. Usando 1080p.");
      res = 1080; sp.edit().putInt("res", 1080).apply();
      s = size(); ok = tryPrepare(s[0], s[1], fps);
    }
    if (!ok) toast("Não consegui configurar a câmera/microfone.");
    try {
      int max = cam.getMaxSupportedFps(new Size(s[0], s[1]));
      if (max > 0 && max < fps) toast("A câmera deste celular chega a " + max + " fps em " + res + "p.");
    } catch (Throwable ignored) { }
    updateFormat();
  }

  boolean tryPrepare(int w, int h, int f) {
    try {
      return stream.prepareVideo(w, h, br * 1_000_000, f, 2, vert ? 90 : 0)
          && stream.prepareAudio(44100, true, 128_000);
    } catch (Throwable e) {
      return false;
    }
  }

  void startPreview() {
    if (stream == null || stream.isOnPreview()) return;
    try {
      stream.startPreview(surface);
      CineFilterRender f = new CineFilterRender();
      f.setAmount(amt);
      filter = f;
      applyLook(false);
      stream.getGlInterface().setFilter(f);
    } catch (Throwable e) {
      toast("Erro ao abrir a câmera: " + e.getMessage());
    }
    ui.postDelayed(this::afterCameraOpen, 900);
  }

  void afterCameraOpen() {
    readCharacteristics();
    if (stab) { try { cam.enableVideoStabilization(); } catch (Throwable ignored) { } }
    if (zoomRange != null && zoom > 1f) { try { cam.setZoom(zoom); } catch (Throwable ignored) { } }
    applyManual();
    updateItems();
  }

  void restartCamera() {
    if (stream == null) return;
    if (stream.isStreaming() || stream.isRecording()) { toast("Pare a gravação/live antes de mudar isso."); return; }
    try { if (stream.isOnPreview()) stream.stopPreview(); stream.release(); } catch (Throwable ignored) { }
    shutterNs = null; iso = null; focus = null;
    prepare();
    if (surfaceReady) startPreview();
  }

  void readCharacteristics() {
    try {
      CameraManager m = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
      CameraCharacteristics c = m.getCameraCharacteristics(String.valueOf(cam.getCurrentCameraId()));
      expRange = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
      isoRange = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
      evRange = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
      Float mf = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
      minFocus = mf == null ? 0f : mf;
      int[] caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
      manualSensor = false;
      if (caps != null) for (int x : caps)
        if (x == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) manualSensor = true;
    } catch (Throwable e) {
      manualSensor = false;
    }
    try { zoomRange = cam.getZoomRange(); } catch (Throwable e) { zoomRange = null; }
  }

  void applyManual() {
    if (cam == null) return;
    final Long sh = shutterNs; final Integer is = iso; final Float fo = focus;
    final int e = ev, awb = AWB_MODES[awbIdx];
    final boolean manual = manualSensor && (sh != null || is != null);
    final long frame = 1_000_000_000L / Math.max(1, fps);
    try {
      cam.setCustomRequest(bld -> {
        if (manual) {
          long exp = sh != null ? sh : (lastExp != null ? Math.min(lastExp, frame) : frame / 2);
          int sens = is != null ? is : (lastIso != null ? lastIso : 400);
          bld.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF);
          bld.set(CaptureRequest.SENSOR_EXPOSURE_TIME, exp);
          bld.set(CaptureRequest.SENSOR_SENSITIVITY, sens);
          bld.set(CaptureRequest.SENSOR_FRAME_DURATION, frame);
        } else {
          bld.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
          bld.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, e);
        }
        bld.set(CaptureRequest.CONTROL_AWB_MODE, awb);
        if (fo != null) {
          bld.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
          bld.set(CaptureRequest.LENS_FOCUS_DISTANCE, fo);
        } else {
          bld.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
        }
        return Unit.INSTANCE;
      });
    } catch (Throwable ex) {
      toast("O celular recusou esse ajuste.");
    }
  }

  // ---------- looks e LUT ----------
  void applyLook(boolean announce) {
    if (filter == null) return;
    filter.setAmount(amt);
    if (lutName != null && !lutName.isEmpty()) {
      try {
        Lut l = Lut.parse(readFile(lutFile(lutName)));
        filter.setLut(l.rgba, l.size);
        if (announce) toast("LUT " + lutName + " ativa");
        return;
      } catch (Throwable e) {
        toast("Não consegui ler a LUT: " + e.getMessage());
        lutName = ""; sp.edit().putString("lut", "").apply();
      }
    }
    filter.setLook(look);
  }

  File lutDir() { File d = new File(getFilesDir(), "luts"); d.mkdirs(); return d; }
  File lutFile(String name) { return new File(lutDir(), name + ".cube"); }

  ArrayList<String> lutNames() {
    ArrayList<String> out = new ArrayList<>();
    File[] fs = lutDir().listFiles();
    if (fs != null) {
      Arrays.sort(fs, (a, c) -> Long.compare(a.lastModified(), c.lastModified()));
      for (File f : fs) if (f.getName().toLowerCase(Locale.ROOT).endsWith(".cube"))
        out.add(f.getName().substring(0, f.getName().length() - 5));
    }
    return out;
  }

  String lookName() { return (lutName != null && !lutName.isEmpty()) ? lutName : LOOKS[look]; }

  static String readFile(File f) throws Exception {
    try (InputStream in = new FileInputStream(f)) { return readAll(in); }
  }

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
    if (req != REQ_LUT || result != RESULT_OK || data == null) return;
    ArrayList<Uri> uris = new ArrayList<>();
    if (data.getClipData() != null) for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
    else if (data.getData() != null) uris.add(data.getData());
    String last = null;
    for (Uri u : uris) {
      try (InputStream in = getContentResolver().openInputStream(u)) {
        String text = readAll(in);
        Lut.parse(text);
        String name = displayName(u);
        try (OutputStream out = new FileOutputStream(lutFile(name))) { out.write(text.getBytes(StandardCharsets.UTF_8)); }
        last = name;
      } catch (Throwable e) {
        toast("LUT inválida: " + e.getMessage());
      }
    }
    if (last != null) {
      lutName = last; sp.edit().putString("lut", last).apply();
      applyLook(true);
      if ("look".equals(sel)) openPanel("look");
      updateItems();
    }
  }

  String displayName(Uri u) {
    String n = null;
    try (android.database.Cursor c = getContentResolver().query(u, new String[]{MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
      if (c != null && c.moveToFirst()) n = c.getString(0);
    } catch (Throwable ignored) { }
    if (n == null) n = "LUT " + (lutNames().size() + 1);
    n = n.replaceAll("(?i)\\.cube$", "").replaceAll("[\\\\/:*?\"<>|]", "_");
    if (n.length() > 40) n = n.substring(0, 40);
    return n;
  }

  // ---------- gravação ----------
  void toggleRec() {
    if (stream == null) return;
    if (!stream.isRecording()) {
      File dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES);
      if (dir == null) dir = getFilesDir();
      dir.mkdirs();
      String name = "CINE_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".mp4";
      recPath = new File(dir, name).getAbsolutePath();
      try {
        stream.startRecord(recPath, new RecordController.Listener() {
          @Override public void onStatusChange(RecordController.Status status) { }
          @Override public void onError(Exception e) { ui.post(() -> toast("Erro na gravação: " + (e == null ? "" : e.getMessage()))); }
        });
        recording = true; recStart = SystemClock.elapsedRealtime();
      } catch (Throwable e) {
        toast("Não consegui gravar: " + e.getMessage());
      }
    } else {
      try { stream.stopRecord(); } catch (Throwable ignored) { }
      recording = false;
      final String p = recPath;
      new Thread(() -> saveToGallery(p)).start();
    }
    updateButtons();
  }

  void saveToGallery(String path) {
    File src = new File(path);
    if (!src.exists()) return;
    try {
      if (Build.VERSION.SDK_INT >= 29) {
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, src.getName());
        v.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CineCam");
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new Exception("sem acesso à galeria");
        try (InputStream in = new FileInputStream(src); OutputStream out = getContentResolver().openOutputStream(uri)) { copy(in, out); }
        v.clear(); v.put(MediaStore.MediaColumns.IS_PENDING, 0);
        getContentResolver().update(uri, v, null, null);
      } else {
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "CineCam");
        dir.mkdirs();
        File dst = new File(dir, src.getName());
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dst)) { copy(in, out); }
        MediaScannerConnection.scanFile(this, new String[]{dst.getAbsolutePath()}, null, null);
      }
      src.delete();
      ui.post(() -> toast("Vídeo salvo na galeria (Filmes/CineCam)"));
    } catch (Throwable e) {
      ui.post(() -> toast("Vídeo salvo em: " + path));
    }
  }

  static void copy(InputStream in, OutputStream out) throws Exception {
    byte[] buf = new byte[1 << 16]; int n;
    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
  }

  // ---------- ao vivo ----------
  class DestChecker implements ConnectChecker {
    final int i;
    DestChecker(int i) { this.i = i; }
    @Override public void onConnectionStarted(String url) { setState(i, "conectando…"); }
    @Override public void onConnectionSuccess() { setState(i, "no ar ✓"); }
    @Override public void onConnectionFailed(String reason) {
      boolean retry = false;
      try { retry = stream.getStreamClient(MultiType.RTMP, i).reTry(5000L, reason, null); } catch (Throwable ignored) { }
      if (retry) setState(i, "reconectando…");
      else {
        setState(i, "falhou");
        ui.post(() -> { toast(DESTS[i][0] + ": " + reason); stopDest(i); });
      }
    }
    @Override public void onDisconnect() { if (destActive[i]) setState(i, "desconectado"); }
    @Override public void onAuthError() { setState(i, "chave recusada"); ui.post(() -> { toast(DESTS[i][0] + ": chave recusada"); stopDest(i); }); }
    @Override public void onAuthSuccess() { }
    @Override public void onNewBitrate(long bitrate) { liveBitrate = bitrate; }
  }

  void setState(int i, String s) { destState[i] = s; ui.post(this::updateStatus); }

  boolean isLive() { for (boolean a : destActive) if (a) return true; return false; }

  void startLive() {
    if (stream == null) return;
    int started = 0;
    for (int i = 0; i < DESTS.length; i++) {
      if (!sp.getBoolean("d" + i + "on", false)) continue;
      String url = sp.getString("d" + i + "url", DESTS[i][1]).trim();
      String key = sp.getString("d" + i + "key", "").trim();
      if (url.isEmpty() || key.isEmpty()) continue;
      String endpoint = url.replaceAll("/+$", "") + "/" + key.replaceAll("^/+", "");
      try {
        stream.startStream(MultiType.RTMP, i, endpoint);
        destActive[i] = true; destState[i] = "conectando…"; started++;
      } catch (Throwable e) {
        toast(DESTS[i][0] + ": " + e.getMessage());
      }
    }
    if (started == 0) { toast("Ative um destino e cole a URL e a chave."); return; }
    liveStart = SystemClock.elapsedRealtime();
    updateButtons(); updateStatus();
  }

  void stopDest(int i) {
    if (!destActive[i]) return;
    try { stream.stopStream(MultiType.RTMP, i); } catch (Throwable ignored) { }
    destActive[i] = false;
    if (!isLive()) { try { stream.stopStream(); } catch (Throwable ignored) { } }
    updateButtons(); updateStatus();
  }

  void stopLive() {
    for (int i = 0; i < DESTS.length; i++) {
      if (destActive[i]) { try { stream.stopStream(MultiType.RTMP, i); } catch (Throwable ignored) { } destActive[i] = false; }
      destState[i] = "";
    }
    try { stream.stopStream(); } catch (Throwable ignored) { }
    updateButtons(); updateStatus();
  }

  void showLiveDialog() {
    if (isLive()) {
      new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
          .setTitle("Encerrar a transmissão?")
          .setPositiveButton("Encerrar", (d, w) -> stopLive())
          .setNegativeButton("Continuar no ar", null).show();
      return;
    }
    LinearLayout box = vbox(); box.setPadding(dp(18), dp(8), dp(18), dp(8));
    box.addView(text("Ative as redes, cole a URL do servidor e a chave de transmissão. Dá para ir ao vivo em várias ao mesmo tempo (cada rede usa mais internet).", 13, DIM));
    final Switch[] sw = new Switch[DESTS.length];
    final EditText[] urls = new EditText[DESTS.length], keys = new EditText[DESTS.length];
    for (int i = 0; i < DESTS.length; i++) {
      LinearLayout card = vbox(); card.setPadding(dp(12), dp(10), dp(12), dp(12));
      card.setBackground(round(0xFF1A1A1E, 12));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(10);
      box.addView(card, lp);
      sw[i] = new Switch(this); sw[i].setText(DESTS[i][0]); sw[i].setTextColor(WHITE); sw[i].setTextSize(16);
      sw[i].setChecked(sp.getBoolean("d" + i + "on", false));
      card.addView(sw[i]);
      urls[i] = field("URL do servidor (rtmp:// ou rtmps://)", sp.getString("d" + i + "url", DESTS[i][1]), false);
      keys[i] = field("Chave de transmissão", sp.getString("d" + i + "key", ""), true);
      final LinearLayout fields = vbox();
      fields.addView(urls[i]); fields.addView(keys[i]);
      fields.addView(text(DESTS[i][2], 12, DIM));
      fields.setVisibility(sw[i].isChecked() ? View.VISIBLE : View.GONE);
      sw[i].setOnCheckedChangeListener((v, on) -> fields.setVisibility(on ? View.VISIBLE : View.GONE));
      card.addView(fields);
    }
    box.addView(text("Qualidade da live: " + br + " Mbps (mude em Configurações). Para Instagram e TikTok use o celular em pé e Orientação Vertical.", 12, DIM));
    ScrollView sv = new ScrollView(this); sv.addView(box);
    new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle("Transmissão ao vivo")
        .setView(sv)
        .setPositiveButton("INICIAR", (d, w) -> {
          SharedPreferences.Editor e = sp.edit();
          for (int i = 0; i < DESTS.length; i++) {
            e.putBoolean("d" + i + "on", sw[i].isChecked());
            e.putString("d" + i + "url", urls[i].getText().toString().trim());
            e.putString("d" + i + "key", keys[i].getText().toString().trim());
          }
          e.apply();
          startLive();
        })
        .setNegativeButton("Salvar e fechar", (d, w) -> {
          SharedPreferences.Editor e = sp.edit();
          for (int i = 0; i < DESTS.length; i++) {
            e.putBoolean("d" + i + "on", sw[i].isChecked());
            e.putString("d" + i + "url", urls[i].getText().toString().trim());
            e.putString("d" + i + "key", keys[i].getText().toString().trim());
          }
          e.apply();
        }).show();
  }

  EditText field(String hint, String value, boolean secret) {
    EditText e = new EditText(this);
    e.setHint(hint); e.setText(value); e.setSingleLine(true);
    e.setTextColor(WHITE); e.setHintTextColor(0xFF666670); e.setTextSize(15);
    e.setInputType(secret ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD)
        : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI));
    return e;
  }

  // ---------- configurações ----------
  void showSettings() {
    final int oRes = res, oFps = fps, oBr = br; final boolean oVert = vert;
    LinearLayout box = vbox(); box.setPadding(dp(18), dp(6), dp(18), dp(10));
    box.addView(seg("Resolução", new String[]{"720p", "1080p", "4K"}, res == 720 ? 0 : res == 2160 ? 2 : 1,
        i -> res = i == 0 ? 720 : i == 2 ? 2160 : 1080));
    box.addView(seg("Quadros por segundo", new String[]{"24", "25", "30", "60"}, Arrays.asList(24, 25, 30, 60).indexOf(fps),
        i -> fps = new int[]{24, 25, 30, 60}[i]));
    final int[] brs = {4, 6, 8, 12, 16, 25};
    int bi = 2; for (int i = 0; i < brs.length; i++) if (brs[i] == br) bi = i;
    box.addView(seg("Qualidade (Mbps) — live: use 4 a 8", new String[]{"4", "6", "8", "12", "16", "25"}, bi, i -> br = brs[i]));
    box.addView(seg("Orientação do vídeo e da live", new String[]{"Horizontal", "Vertical"}, vert ? 1 : 0, i -> vert = i == 1));
    box.addView(seg("Grade (regra dos terços)", new String[]{"Ligada", "Desligada"}, gridOn ? 0 : 1, i -> { gridOn = i == 0; grid.invalidate(); }));
    box.addView(seg("Estabilização", new String[]{"Ligada", "Desligada"}, stab ? 0 : 1, i -> {
      stab = i == 0;
      try { if (stab) cam.enableVideoStabilization(); else cam.disableVideoStabilization(); } catch (Throwable ignored) { }
    }));
    ArrayList<String> luts = lutNames();
    box.addView(text("LUTs instaladas", 13, ACC));
    if (luts.isEmpty()) box.addView(text("Nenhuma. Instale em LOOK → + Instalar LUT (arquivos .cube).", 13, DIM));
    for (String n : luts) {
      TextView t = chip("Excluir  " + n, false);
      t.setOnClickListener(v -> {
        lutFile(n).delete();
        if (n.equals(lutName)) { lutName = ""; sp.edit().putString("lut", "").apply(); applyLook(false); }
        v.setVisibility(View.GONE); updateItems();
      });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.topMargin = dp(6);
      box.addView(t, lp);
    }
    box.addView(text("Controles manuais neste celular: " + (manualSensor ? "obturador e ISO liberados" : "obturador/ISO não liberados (ficam em automático)"), 12, DIM));
    ScrollView sv = new ScrollView(this); sv.addView(box);
    new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle("Configurações").setView(sv)
        .setPositiveButton("OK", null)
        .setOnDismissListener(d -> {
          sp.edit().putInt("res", res).putInt("fps", fps).putInt("br", br).putBoolean("vert", vert)
              .putBoolean("grid", gridOn).putBoolean("stab", stab).apply();
          if (res != oRes || fps != oFps || br != oBr || vert != oVert) {
            if (stream != null && (stream.isStreaming() || stream.isRecording())) {
              res = oRes; fps = oFps; br = oBr; vert = oVert;
              sp.edit().putInt("res", res).putInt("fps", fps).putInt("br", br).putBoolean("vert", vert).apply();
              toast("Pare a gravação/live para mudar formato.");
            } else restartCamera();
          }
          updateItems();
        }).show();
  }

  interface Pick { void p(int i); }

  View seg(String title, String[] opts, int cur, Pick pick) {
    LinearLayout col = vbox();
    TextView t = text(title, 13, ACC); t.setPadding(0, dp(14), 0, dp(6));
    col.addView(t);
    HorizontalScrollView hs = new HorizontalScrollView(this); hs.setHorizontalScrollBarEnabled(false);
    LinearLayout row = new LinearLayout(this);
    final TextView[] cs = new TextView[opts.length];
    for (int i = 0; i < opts.length; i++) {
      final int ix = i;
      cs[i] = chip(opts[i], i == cur);
      cs[i].setOnClickListener(v -> {
        for (int k = 0; k < cs.length; k++) styleChip(cs[k], k == ix);
        pick.p(ix);
      });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.rightMargin = dp(6);
      row.addView(cs[i], lp);
    }
    hs.addView(row); col.addView(hs);
    return col;
  }

  // ---------- painel de ajuste ----------
  void openPanel(String key) {
    if (cam == null) return;
    sel = key;
    pChips.removeAllViews(); seekFn = null;
    pSeekRow.setVisibility(View.GONE); pAuto.setVisibility(View.GONE); pChipsScroll.setVisibility(View.VISIBLE);
    String title = key;
    switch (key) {
      case "fps": {
        title = "QUADROS POR SEGUNDO";
        for (int f : new int[]{24, 25, 30, 60}) addChip(f + " fps", f == fps, () -> {
          if (f == fps) return;
          int old = fps; fps = f; sp.edit().putInt("fps", f).apply();
          if (stream.isStreaming() || stream.isRecording()) { fps = old; toast("Pare a gravação/live antes."); return; }
          restartCamera(); openPanel("fps");
        });
        break;
      }
      case "shutter": {
        title = "OBTURADOR";
        if (!manualSensor || expRange == null) { unsupported("obturador manual"); return; }
        final long max = Math.min(expRange.getUpper(), 1_000_000_000L / fps), min = Math.max(expRange.getLower(), 1_000_000_000L / 8000);
        for (int d : new int[]{24, 30, 48, 50, 60, 100, 120, 125, 250, 500, 1000, 2000, 4000}) {
          long ns = 1_000_000_000L / d;
          if (ns < min || ns > max) continue;
          addChip("1/" + d, shutterNs != null && Math.abs(shutterNs - ns) < ns / 50, () -> { shutterNs = ns; applyManual(); openPanel("shutter"); });
        }
        setupSeek(true, min, max, shutterNs != null ? shutterNs : (lastExp != null ? lastExp : max / 2),
            v -> { shutterNs = (long) v; applyManual(); });
        showAuto(shutterNs == null, () -> { shutterNs = null; applyManual(); openPanel("shutter"); });
        break;
      }
      case "iso": {
        title = "ISO";
        if (!manualSensor || isoRange == null) { unsupported("ISO manual"); return; }
        for (int v : new int[]{50, 100, 200, 400, 800, 1600, 3200, 6400}) {
          if (v < isoRange.getLower() || v > isoRange.getUpper()) continue;
          addChip(String.valueOf(v), iso != null && iso == v, () -> { iso = v; applyManual(); openPanel("iso"); });
        }
        setupSeek(true, isoRange.getLower(), isoRange.getUpper(), iso != null ? iso : (lastIso != null ? lastIso : 400),
            v -> { iso = (int) Math.round(v); applyManual(); });
        showAuto(iso == null, () -> { iso = null; applyManual(); openPanel("iso"); });
        break;
      }
      case "ev": {
        title = "EXPOSIÇÃO";
        if (evRange == null || evRange.getLower().equals(evRange.getUpper())) { unsupported("compensação de exposição"); return; }
        setupSeek(false, evRange.getLower(), evRange.getUpper(), ev, v -> { ev = (int) Math.round(v); applyManual(); });
        showAuto(ev == 0, () -> { ev = 0; applyManual(); openPanel("ev"); });
        break;
      }
      case "wb": {
        title = "BALANÇO DE BRANCO";
        for (int i = 0; i < AWB_NAMES.length; i++) {
          final int ix = i;
          addChip(AWB_NAMES[i], awbIdx == i, () -> { awbIdx = ix; applyManual(); openPanel("wb"); });
        }
        break;
      }
      case "focus": {
        title = "FOCO";
        if (minFocus <= 0f) { unsupported("foco manual"); return; }
        setupSeek(false, 0, minFocus, focus != null ? focus : 0f, v -> { focus = (float) v; applyManual(); });
        showAuto(focus == null, () -> { focus = null; applyManual(); openPanel("focus"); });
        pAuto.setText("AF");
        break;
      }
      case "zoom": {
        title = "ZOOM";
        if (zoomRange == null || zoomRange.getUpper() <= zoomRange.getLower()) { unsupported("zoom"); return; }
        for (float z : new float[]{1f, 2f, 3f, 5f, 10f}) {
          if (z < zoomRange.getLower() || z > zoomRange.getUpper()) continue;
          addChip((int) z + "x", Math.abs(zoom - z) < 0.05f, () -> { setZoom(z); openPanel("zoom"); });
        }
        setupSeek(zoomRange.getLower() > 0, zoomRange.getLower(), zoomRange.getUpper(), zoom, v -> setZoom((float) v));
        break;
      }
      case "look": {
        title = "LOOK";
        boolean usingLut = lutName != null && !lutName.isEmpty();
        for (int i = 0; i < LOOKS.length; i++) {
          final int ix = i;
          addChip(LOOKS[i], !usingLut && look == i, () -> {
            look = ix; lutName = ""; sp.edit().putInt("look", ix).putString("lut", "").apply(); applyLook(false); openPanel("look");
          });
        }
        for (String n : lutNames()) {
          TextView c = addChip("LUT · " + n, n.equals(lutName), () -> {
            lutName = n; sp.edit().putString("lut", n).apply(); applyLook(true); openPanel("look");
          });
          c.setOnLongClickListener(v -> {
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Excluir a LUT " + n + "?")
                .setPositiveButton("Excluir", (d, w) -> {
                  lutFile(n).delete();
                  if (n.equals(lutName)) { lutName = ""; sp.edit().putString("lut", "").apply(); applyLook(false); }
                  openPanel("look");
                }).setNegativeButton("Cancelar", null).show();
            return true;
          });
        }
        TextView add = addChip("+ Instalar LUT", false, this::pickLut);
        add.setTextColor(ACC);
        setupSeek(false, 0, 1, amt, v -> {
          amt = (float) v; sp.edit().putFloat("amt", amt).apply(); if (filter != null) filter.setAmount(amt);
        });
        break;
      }
    }
    pTitle.setText(title);
    panel.setVisibility(View.VISIBLE);
    updateItems();
  }

  void unsupported(String what) {
    toast("Este celular não libera " + what + " para apps.");
    closePanel();
  }

  void closePanel() { sel = null; panel.setVisibility(View.GONE); updateItems(); }

  void setZoom(float z) {
    if (zoomRange == null) return;
    zoom = Math.max(zoomRange.getLower(), Math.min(zoomRange.getUpper(), z));
    try { cam.setZoom(zoom); } catch (Throwable ignored) { }
    updateItems();
  }

  TextView addChip(String label, boolean on, Runnable r) {
    TextView c = chip(label, on);
    c.setOnClickListener(v -> r.run());
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.rightMargin = dp(6);
    pChips.addView(c, lp);
    return c;
  }

  interface Val { void v(double x); }

  void setupSeek(boolean log, double min, double max, double cur, Val val) {
    pSeekRow.setVisibility(View.VISIBLE);
    final double mn = log ? Math.max(min, 1e-9) : min;
    seekFn = pos -> {
      double t = pos / 1000.0;
      double v = log ? mn * Math.pow(max / mn, t) : mn + (max - mn) * t;
      val.v(v);
      updateItems();
    };
    double t = max <= mn ? 0 : (log ? Math.log(Math.max(cur, mn) / mn) / Math.log(max / mn) : (cur - mn) / (max - mn));
    pSeek.setProgress((int) Math.round(Math.max(0, Math.min(1, t)) * 1000));
  }

  void showAuto(boolean on, Runnable r) {
    pAuto.setVisibility(View.VISIBLE); pAuto.setText("AUTO");
    styleChip(pAuto, on);
    pAuto.setOnClickListener(v -> r.run());
  }

  // ---------- textos ----------
  String itemValue(String k) {
    switch (k) {
      case "fps": return String.valueOf(fps);
      case "shutter": return shutterNs == null ? "AUTO" : fmtShutter(shutterNs);
      case "iso": return iso == null ? "AUTO" : String.valueOf(iso);
      case "ev": return ev == 0 ? "0" : (ev > 0 ? "+" + ev : String.valueOf(ev));
      case "wb": return AWB_SHORT[awbIdx];
      case "focus": return focus == null ? "AF" : (focus < 0.01f ? "∞" : String.format(Locale.US, "%.2fm", 1f / focus));
      case "zoom": return String.format(Locale.US, "%.1fx", zoom);
      case "look": return lookName();
    }
    return "";
  }

  static String fmtShutter(long ns) {
    double s = ns / 1e9;
    return s >= 0.4 ? String.format(Locale.US, "%.1fs", s) : "1/" + Math.round(1 / s);
  }

  boolean isManual(String k) {
    switch (k) {
      case "shutter": return shutterNs != null;
      case "iso": return iso != null;
      case "ev": return ev != 0;
      case "wb": return awbIdx != 0;
      case "focus": return focus != null;
      case "zoom": return zoom > 1.01f;
      case "look": return look != 0 || (lutName != null && !lutName.isEmpty());
      case "fps": return fps >= 50;
    }
    return false;
  }

  static final String[][] ITEMS = {{"fps", "FPS"}, {"shutter", "OBTURADOR"}, {"iso", "ISO"}, {"ev", "EXPOSIÇÃO"},
      {"wb", "BAL. BRANCO"}, {"focus", "FOCO"}, {"zoom", "ZOOM"}, {"look", "LOOK"}};

  void updateItems() {
    for (int i = 0; i < items.getChildCount(); i++) {
      View v = items.getChildAt(i);
      String k = (String) v.getTag();
      TextView val = v.findViewWithTag("v");
      val.setText(itemValue(k));
      val.setTextColor(isManual(k) ? ACC : WHITE);
      v.setBackgroundColor(k.equals(sel) ? 0x22FFFFFF : 0);
    }
    if (pValue != null && sel != null) pValue.setText(itemValue(sel));
    if (tLook != null) tLook.setText(lookName());
    if ("shutter".equals(sel) && shutterNs != null) pValue.setText(fmtShutter(shutterNs) + "  ·  " + Math.round(360.0 * fps * shutterNs / 1e9) + "°");
    if ("look".equals(sel)) pValue.setText(Math.round(amt * 100) + "%");
  }

  void updateFormat() {
    if (tFormat == null) return;
    String r = res == 2160 ? "4K" : res + "p";
    tFormat.setText(r + " " + fps + (vert ? " · V" : ""));
  }

  void updateButtons() {
    boolean live = isLive();
    bRec.setBackground(circle(recording ? 0xFF7A1010 : REC, recording ? 10 : 100));
    bRec.setText(recording ? "■" : "");
    bLive.setBackground(round(live ? REC : 0x33FFFFFF, 22));
    bLive.setText(live ? "AO VIVO" : "LIVE");
    tLive.setVisibility(live ? View.VISIBLE : View.GONE);
  }

  void updateStatus() {
    StringBuilder s = new StringBuilder();
    for (int i = 0; i < DESTS.length; i++) if (destActive[i]) {
      if (s.length() > 0) s.append("   ");
      s.append(DESTS[i][0]).append(": ").append(destState[i]);
    }
    if (s.length() > 0 && liveBitrate > 0) s.append(String.format(Locale.US, "   %.1f Mbps", liveBitrate / 1e6));
    tStatus.setText(s.toString());
    tStatus.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
  }

  final Runnable ticker = new Runnable() {
    @Override public void run() {
      if (tClock != null) {
        int f = Math.max(1, fps);
        if (recording) {
          tClock.setText(tc(SystemClock.elapsedRealtime() - recStart, f)); tClock.setTextColor(REC);
        } else {
          java.util.Calendar c = java.util.Calendar.getInstance();
          long ms = ((c.get(java.util.Calendar.HOUR_OF_DAY) * 60L + c.get(java.util.Calendar.MINUTE)) * 60 + c.get(java.util.Calendar.SECOND)) * 1000 + c.get(java.util.Calendar.MILLISECOND);
          tClock.setText(tc(ms, f)); tClock.setTextColor(WHITE);
        }
        if (isLive()) { tLive.setText("AO VIVO " + tc(SystemClock.elapsedRealtime() - liveStart, f).substring(0, 8)); updateStatus(); }
      }
      ui.postDelayed(this, 100);
    }
  };

  static String tc(long ms, int fps) {
    long s = ms / 1000; int fr = (int) ((ms % 1000) * fps / 1000);
    return String.format(Locale.US, "%02d:%02d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60, fr);
  }

  // ---------- montagem da tela ----------
  void buildUi() {
    root = new FrameLayout(this);
    root.setBackgroundColor(Color.BLACK);
    surface = new SurfaceView(this);
    surface.getHolder().addCallback(this);
    root.addView(surface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
    grid = new GridView(this);
    root.addView(grid, new FrameLayout.LayoutParams(-1, -1));

    // toque: foco e pinça de zoom
    surface.setOnTouchListener((v, e) -> {
      if (cam == null) return true;
      if (e.getPointerCount() > 1) {
        try { cam.setZoom(e); zoom = cam.getZoom(); updateItems(); } catch (Throwable ignored) { }
      } else if (e.getAction() == MotionEvent.ACTION_UP && e.getEventTime() - e.getDownTime() < 300) {
        if (sel != null) { closePanel(); return true; }
        if (focus == null) { try { cam.tapToFocus(v, e); } catch (Throwable ignored) { } }
        grid.focusAt(e.getX(), e.getY());
      }
      return true;
    });

    // barra superior
    LinearLayout top = new LinearLayout(this);
    top.setGravity(Gravity.CENTER_VERTICAL);
    top.setBackgroundColor(BAR);
    top.setPadding(dp(6), dp(4), dp(10), dp(4));
    TextView bSet = iconBtn("⚙"); bSet.setOnClickListener(v -> showSettings());
    top.addView(bSet);
    top.addView(info("FORMATO", tFormat = text("", 14, WHITE)));
    top.addView(info("LOOK", tLook = text("", 14, WHITE)));
    tClock = text("00:00:00:00", 21, WHITE); tClock.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
    tClock.setGravity(Gravity.CENTER);
    top.addView(tClock, new LinearLayout.LayoutParams(0, -2, 1));
    tLive = text("AO VIVO", 13, Color.WHITE); tLive.setBackground(round(REC, 6)); tLive.setPadding(dp(8), dp(3), dp(8), dp(3));
    tLive.setVisibility(View.GONE);
    top.addView(tLive);
    bTorch = iconBtn("⚡");
    bTorch.setOnClickListener(v -> {
      if (cam == null) return;
      try { if (torch) cam.disableLantern(); else cam.enableLantern(); torch = !torch; } catch (Throwable e) { toast("Sem lanterna nesta câmera."); }
      bTorch.setTextColor(torch ? ACC : WHITE);
    });
    top.addView(bTorch);
    root.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

    tStatus = text("", 13, OK);
    tStatus.setBackground(round(0xCC000000, 8));
    tStatus.setPadding(dp(10), dp(6), dp(10), dp(6));
    tStatus.setVisibility(View.GONE);
    FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
    slp.topMargin = dp(56);
    root.addView(tStatus, slp);

    // coluna da direita
    LinearLayout right = vbox();
    right.setGravity(Gravity.CENTER_HORIZONTAL);
    right.setPadding(dp(8), dp(8), dp(8), dp(8));
    TextView bSwitch = iconBtn("⟲");
    bSwitch.setOnClickListener(v -> {
      if (cam == null) return;
      try { cam.switchCamera(); } catch (Throwable e) { toast("Não deu para trocar de câmera."); }
      shutterNs = null; iso = null; focus = null; zoom = 1f; torch = false; bTorch.setTextColor(WHITE);
      ui.postDelayed(this::afterCameraOpen, 900);
    });
    right.addView(bSwitch);
    bRec = new TextView(this); bRec.setGravity(Gravity.CENTER); bRec.setTextColor(Color.WHITE); bRec.setTextSize(20);
    FrameLayout recWrap = new FrameLayout(this);
    recWrap.setBackground(ring());
    recWrap.setPadding(dp(6), dp(6), dp(6), dp(6));
    recWrap.addView(bRec, new FrameLayout.LayoutParams(dp(54), dp(54), Gravity.CENTER));
    bRec.setOnClickListener(v -> toggleRec());
    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2); rlp.topMargin = dp(16); rlp.bottomMargin = dp(16);
    right.addView(recWrap, rlp);
    bLive = text("LIVE", 12, Color.WHITE); bLive.setGravity(Gravity.CENTER);
    bLive.setTypeface(Typeface.DEFAULT_BOLD);
    bLive.setPadding(dp(10), dp(8), dp(10), dp(8));
    bLive.setOnClickListener(v -> showLiveDialog());
    right.addView(bLive, new LinearLayout.LayoutParams(dp(66), -2));
    FrameLayout.LayoutParams rp = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL);
    root.addView(right, rp);

    // painel + barra inferior
    LinearLayout bottom = vbox();
    panel = vbox(); panel.setBackgroundColor(0xEE121214); panel.setPadding(dp(14), dp(10), dp(14), dp(10));
    panel.setVisibility(View.GONE);
    LinearLayout ph = new LinearLayout(this); ph.setGravity(Gravity.CENTER_VERTICAL);
    pTitle = text("", 13, WHITE); pTitle.setTypeface(Typeface.DEFAULT_BOLD);
    ph.addView(pTitle);
    pValue = text("", 13, ACC); pValue.setPadding(dp(12), 0, 0, 0);
    ph.addView(pValue, new LinearLayout.LayoutParams(0, -2, 1));
    pAuto = chip("AUTO", false);
    ph.addView(pAuto);
    TextView pX = chip("✕", false); pX.setOnClickListener(v -> closePanel());
    LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(-2, -2); xl.leftMargin = dp(8);
    ph.addView(pX, xl);
    panel.addView(ph);
    pChipsScroll = new HorizontalScrollView(this); pChipsScroll.setHorizontalScrollBarEnabled(false);
    pChips = new LinearLayout(this);
    pChipsScroll.addView(pChips);
    LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2); cl.topMargin = dp(8);
    panel.addView(pChipsScroll, cl);
    pSeekRow = new LinearLayout(this); pSeekRow.setGravity(Gravity.CENTER_VERTICAL);
    TextView minus = chip("−", false), plus = chip("+", false);
    pSeek = new SeekBar(this); pSeek.setMax(1000);
    pSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) { if (fromUser && seekFn != null) seekFn.set(p); }
      @Override public void onStartTrackingTouch(SeekBar s) { }
      @Override public void onStopTrackingTouch(SeekBar s) { }
    });
    minus.setOnClickListener(v -> { pSeek.setProgress(Math.max(0, pSeek.getProgress() - 10)); if (seekFn != null) seekFn.set(pSeek.getProgress()); });
    plus.setOnClickListener(v -> { pSeek.setProgress(Math.min(1000, pSeek.getProgress() + 10)); if (seekFn != null) seekFn.set(pSeek.getProgress()); });
    pSeekRow.addView(minus);
    pSeekRow.addView(pSeek, new LinearLayout.LayoutParams(0, dp(44), 1));
    pSeekRow.addView(plus);
    LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2); sl.topMargin = dp(8);
    panel.addView(pSeekRow, sl);
    bottom.addView(panel, new LinearLayout.LayoutParams(-1, -2));

    HorizontalScrollView hs = new HorizontalScrollView(this);
    hs.setHorizontalScrollBarEnabled(false);
    hs.setFillViewport(true);
    hs.setBackgroundColor(BAR);
    items = new LinearLayout(this);
    for (String[] it : ITEMS) {
      LinearLayout cell = vbox(); cell.setGravity(Gravity.CENTER);
      cell.setPadding(dp(10), dp(6), dp(10), dp(6));
      cell.setTag(it[0]);
      cell.setMinimumWidth(dp(84));
      cell.addView(text(it[1], 10, DIM));
      TextView val = text("—", 16, WHITE); val.setTypeface(Typeface.DEFAULT_BOLD); val.setTag("v");
      cell.addView(val);
      cell.setOnClickListener(v -> { if (it[0].equals(sel)) closePanel(); else openPanel(it[0]); });
      items.addView(cell, new LinearLayout.LayoutParams(-2, -1, 1));
    }
    hs.addView(items, new FrameLayout.LayoutParams(-1, -2));
    bottom.addView(hs, new LinearLayout.LayoutParams(-1, dp(56)));
    root.addView(bottom, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

    setContentView(root);
    updateFormat(); updateItems(); updateButtons();
  }

  View info(String label, TextView value) {
    LinearLayout l = vbox();
    l.setPadding(dp(8), 0, dp(8), 0);
    l.addView(text(label, 9, DIM));
    value.setTypeface(Typeface.DEFAULT_BOLD);
    l.addView(value);
    return l;
  }

  TextView iconBtn(String s) {
    TextView t = text(s, 22, WHITE);
    t.setGravity(Gravity.CENTER);
    t.setMinWidth(dp(44)); t.setMinHeight(dp(44));
    return t;
  }

  LinearLayout vbox() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }

  TextView text(String s, int sp, int color) {
    TextView t = new TextView(this);
    t.setText(s); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); t.setTextColor(color);
    return t;
  }

  TextView chip(String s, boolean on) {
    TextView t = text(s, 14, WHITE);
    t.setGravity(Gravity.CENTER);
    t.setPadding(dp(12), dp(8), dp(12), dp(8));
    t.setMinHeight(dp(38));
    styleChip(t, on);
    return t;
  }

  void styleChip(TextView t, boolean on) {
    t.setBackground(round(on ? ACC : CHIP, 9));
    t.setTextColor(on ? Color.BLACK : WHITE);
    t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
  }

  GradientDrawable round(int color, int radiusDp) {
    GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(radiusDp)); return g;
  }

  GradientDrawable circle(int color, int radiusDp) { return round(color, radiusDp); }

  GradientDrawable ring() {
    GradientDrawable g = new GradientDrawable(); g.setShape(GradientDrawable.OVAL);
    g.setColor(0); g.setStroke(dp(3), Color.WHITE); return g;
  }

  int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

  void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

  void hideBars() {
    getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
  }

  @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) hideBars(); }

  /** Grade dos terços + quadradinho de foco. */
  class GridView extends View {
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), fp = new Paint(Paint.ANTI_ALIAS_FLAG);
    float fx = -1, fy = -1; long fAt = 0;
    GridView(Context c) {
      super(c);
      p.setColor(0x66FFFFFF); p.setStrokeWidth(dp(1));
      fp.setColor(ACC); fp.setStyle(Paint.Style.STROKE); fp.setStrokeWidth(dp(2));
    }
    void focusAt(float x, float y) { fx = x; fy = y; fAt = SystemClock.uptimeMillis(); invalidate(); postDelayed(this::invalidate, 1000); }
    @Override protected void onDraw(Canvas c) {
      int w = getWidth(), h = getHeight();
      if (gridOn) {
        for (int i = 1; i < 3; i++) {
          c.drawLine(w * i / 3f, 0, w * i / 3f, h, p);
          c.drawLine(0, h * i / 3f, w, h * i / 3f, p);
        }
      }
      if (fx >= 0 && SystemClock.uptimeMillis() - fAt < 900) {
        float r = dp(36);
        c.drawRect(fx - r, fy - r, fx + r, fy + r, fp);
      }
    }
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
