package com.pedro.encoder.input.gl.render.filters;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.opengl.Matrix;
import android.os.SystemClock;
import android.view.Surface;

import com.pedro.encoder.utils.gl.GlUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Camada de cena do estúdio ao vivo (estilo OBS). Ordem de desenho, de trás para frente:
 *  1. câmera (ou o fundo/capa da cena, quando a câmera está desligada)
 *  2. vídeo da cena (tocado pelo MediaPlayer direto numa textura do celular)
 *  3. textos e imagens fixos
 *  4. até 3 textos/imagens animados (letreiro, deslizar, surgir, pulsar...)
 */
public class OverlayFilterRender extends BaseFilterRender {

  public static final int MAX_SPRITES = 3;

  /** Animações (mesmos números usados pelo estúdio). */
  public static final int ANIM_NONE = 0, ANIM_MARQUEE_LEFT = 1, ANIM_MARQUEE_RIGHT = 2, ANIM_CREDITS = 3,
      ANIM_SLIDE_IN = 4, ANIM_FADE_IN = 5, ANIM_PULSE = 6, ANIM_RISE_IN = 7, ANIM_ZOOM_IN = 8;

  /** Um texto/imagem animado: bitmap próprio + posição base (0..1 do quadro, origem no canto de cima). */
  public static class Sprite {
    public Bitmap bmp;
    public float x, y, w, h;
    public int anim;
    public float speed = 1f;
    public long start;
  }

  private static final String VERTEX =
      "uniform mat4 uMVPMatrix;\n" +
      "uniform mat4 uSTMatrix;\n" +
      "attribute vec4 aPosition;\n" +
      "attribute vec4 aTextureCoord;\n" +
      "varying vec2 vTextureCoord;\n" +
      "void main() {\n" +
      "  gl_Position = uMVPMatrix * aPosition;\n" +
      "  vTextureCoord = (uSTMatrix * aTextureCoord).xy;\n" +
      "}\n";

  private static final String FRAGMENT =
      "#extension GL_OES_EGL_image_external : require\n" +
      "precision mediump float;\n" +
      "varying vec2 vTextureCoord;\n" +
      "uniform sampler2D uSampler;\n" +
      "uniform sampler2D uBg;\n" +
      "uniform sampler2D uOv;\n" +
      "uniform samplerExternalOES uVid;\n" +
      "uniform sampler2D uSp0;\n" +
      "uniform sampler2D uSp1;\n" +
      "uniform sampler2D uSp2;\n" +
      "uniform float uCam, uHasBg, uHasOv, uHasVid;\n" +
      "uniform vec4 uVidR;\n" +
      "uniform mat4 uVidM;\n" +
      "uniform vec4 uSpR0, uSpR1, uSpR2;\n" +
      "uniform float uSpA0, uSpA1, uSpA2;\n" +
      "vec3 sprite(vec3 c, vec2 f, sampler2D s, vec4 r, float a) {\n" +
      "  if (a <= 0. || f.x < r.x || f.x > r.z || f.y < r.y || f.y > r.w) return c;\n" +
      "  vec4 o = texture2D(s, (f - r.xy) / (r.zw - r.xy));\n" +
      "  return c * (1. - o.a * a) + o.rgb * a;\n" +
      "}\n" +
      "void main(){\n" +
      "  vec2 f = vec2(vTextureCoord.x, 1. - vTextureCoord.y);\n" +   // posição no quadro, origem em cima
      "  vec3 c = vec3(0.);\n" +
      "  if (uCam > .5) c = texture2D(uSampler, vTextureCoord).rgb;\n" +
      "  else if (uHasBg > .5) c = texture2D(uBg, f).rgb;\n" +
      "  if (uHasVid > .5 && f.x >= uVidR.x && f.x <= uVidR.z && f.y >= uVidR.y && f.y <= uVidR.w) {\n" +
      "    vec2 l = (f - uVidR.xy) / (uVidR.zw - uVidR.xy);\n" +
      "    c = texture2D(uVid, (uVidM * vec4(l.x, 1. - l.y, 0., 1.)).xy).rgb;\n" +
      "  }\n" +
      "  if (uHasOv > .5) { vec4 o = texture2D(uOv, f); c = c * (1. - o.a) + o.rgb; }\n" +
      "  c = sprite(c, f, uSp0, uSpR0, uSpA0);\n" +
      "  c = sprite(c, f, uSp1, uSpR1, uSpA1);\n" +
      "  c = sprite(c, f, uSp2, uSpR2, uSpA2);\n" +
      "  gl_FragColor = vec4(c, 1.);\n" +
      "}\n";

  private final float[] squareVertexDataFilter = {
      -1f, -1f, 0f, 0f, 0f,
      1f, -1f, 0f, 1f, 0f,
      -1f, 1f, 0f, 0f, 1f,
      1f, 1f, 0f, 1f, 1f,
  };

  private int program = -1;
  private int aPositionHandle = -1, aTextureHandle = -1, uMVPMatrixHandle = -1, uSTMatrixHandle = -1, uSamplerHandle = -1;
  private int uBgH, uOvH, uVidH, uCamH, uHasBgH, uHasOvH, uHasVidH, uVidRH, uVidMH;
  private final int[] uSpH = new int[MAX_SPRITES], uSpRH = new int[MAX_SPRITES], uSpAH = new int[MAX_SPRITES];

  // texturas comuns (bitmap)
  private final Tex bg = new Tex(), ov = new Tex();
  private final Tex[] spTex = {new Tex(), new Tex(), new Tex()};
  private volatile Sprite[] pendingSprites = null;
  private Sprite[] sprites = new Sprite[0];

  private volatile boolean showCamera = true;
  private volatile int frameW = 0, frameH = 0;

  // vídeo
  private int vidTex = -1;
  private SurfaceTexture vidSt;
  private volatile Surface vidSurface;
  private volatile boolean vidFrame = false, vidOn = false, vidHasFrame = false;
  private volatile float[] vidRect = {0, 0, 1, 1};
  private final float[] vidM = new float[16];

  /** Textura que recebe um bitmap quando ele muda (o envio é feito na thread do desenho). */
  private static class Tex {
    int id = -1;
    volatile Bitmap pending;
    volatile boolean clear;
    boolean has;

    void set(Bitmap b) { if (b == null) { pending = null; clear = true; } else { clear = false; pending = b; } }

    void upload() {
      if (clear) { clear = false; has = false; }
      Bitmap b = pending;
      if (b == null) return;
      pending = null;
      if (b.isRecycled()) return;
      if (id == -1) { int[] t = new int[1]; GLES20.glGenTextures(1, t, 0); id = t[0]; }
      GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
      GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0);
      has = true;
    }

    void bind(int unit, int handle) {
      GLES20.glUniform1i(handle, unit);
      GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, has && id != -1 ? id : 0);
    }

    void delete() { if (id != -1) { GLES20.glDeleteTextures(1, new int[]{id}, 0); id = -1; } has = false; }
  }

  public OverlayFilterRender() {
    squareVertex = ByteBuffer.allocateDirect(squareVertexDataFilter.length * FLOAT_SIZE_BYTES)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer();
    squareVertex.put(squareVertexDataFilter).position(0);
    Matrix.setIdentityM(MVPMatrix, 0);
    Matrix.setIdentityM(STMatrix, 0);
    Matrix.setIdentityM(vidM, 0);
  }

  // ------------------------------------------------------------------ chamado pelo estúdio (thread da tela)

  /** Compatível com a versão anterior: só a camada de textos/imagens. */
  public void setOverlay(Bitmap b, boolean camera) { showCamera = camera; ov.set(b); }

  /** Cena completa: fundo (capa, só sem câmera), camada fixa e os animados. */
  public void setScene(boolean camera, Bitmap background, Bitmap front, Sprite[] anim) {
    showCamera = camera;
    bg.set(camera ? null : background);
    ov.set(front);
    pendingSprites = anim == null ? new Sprite[0] : anim;
  }

  /** Superfície onde o MediaPlayer desenha o vídeo (null até o vídeo da câmera começar). */
  public Surface getVideoSurface() { return vidSurface; }

  /** Liga/desliga o vídeo e define o retângulo dele (0..1, origem em cima: esquerda, topo, direita, baixo). */
  public void setVideo(boolean on, float l, float t, float r, float b) {
    vidRect = new float[]{l, t, r, b};
    vidOn = on;
    if (!on) vidHasFrame = false;
  }

  /** Tamanho real do quadro que passa pelo filtro (0 até o primeiro desenho). */
  public int getFrameWidth() { return frameW; }
  public int getFrameHeight() { return frameH; }

  // ------------------------------------------------------------------ OpenGL
  @Override
  protected void initGlFilter(Context context) {
    program = GlUtil.createProgram(VERTEX, FRAGMENT);
    aPositionHandle = GLES20.glGetAttribLocation(program, "aPosition");
    aTextureHandle = GLES20.glGetAttribLocation(program, "aTextureCoord");
    uMVPMatrixHandle = GLES20.glGetUniformLocation(program, "uMVPMatrix");
    uSTMatrixHandle = GLES20.glGetUniformLocation(program, "uSTMatrix");
    uSamplerHandle = GLES20.glGetUniformLocation(program, "uSampler");
    uBgH = GLES20.glGetUniformLocation(program, "uBg");
    uOvH = GLES20.glGetUniformLocation(program, "uOv");
    uVidH = GLES20.glGetUniformLocation(program, "uVid");
    uCamH = GLES20.glGetUniformLocation(program, "uCam");
    uHasBgH = GLES20.glGetUniformLocation(program, "uHasBg");
    uHasOvH = GLES20.glGetUniformLocation(program, "uHasOv");
    uHasVidH = GLES20.glGetUniformLocation(program, "uHasVid");
    uVidRH = GLES20.glGetUniformLocation(program, "uVidR");
    uVidMH = GLES20.glGetUniformLocation(program, "uVidM");
    for (int i = 0; i < MAX_SPRITES; i++) {
      uSpH[i] = GLES20.glGetUniformLocation(program, "uSp" + i);
      uSpRH[i] = GLES20.glGetUniformLocation(program, "uSpR" + i);
      uSpAH[i] = GLES20.glGetUniformLocation(program, "uSpA" + i);
    }
    // textura "externa" para o vídeo: o MediaPlayer escreve nela pela Surface
    try {
      int[] t = new int[1];
      GLES20.glGenTextures(1, t, 0);
      vidTex = t[0];
      GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, vidTex);
      GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
      GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
      GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
      GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
      vidSt = new SurfaceTexture(vidTex);
      vidSt.setOnFrameAvailableListener(st -> vidFrame = true);
      vidSurface = new Surface(vidSt);
    } catch (Throwable e) {
      vidSurface = null;
    }
  }

  private void uploadSprites() {
    Sprite[] ns = pendingSprites;
    if (ns == null) return;
    pendingSprites = null;
    int n = Math.min(MAX_SPRITES, ns.length);
    for (int i = 0; i < MAX_SPRITES; i++) spTex[i].set(i < n ? ns[i].bmp : null);
    for (Tex t : spTex) t.upload();
    Sprite[] keep = new Sprite[n];
    System.arraycopy(ns, 0, keep, 0, n);
    sprites = keep;
  }

  /** Posição/transparência do animado agora: {esquerda, topo, direita, baixo, alfa}. */
  static float[] animate(Sprite s, long now) {
    float t = Math.max(0, (now - s.start) / 1000f);
    float v = Math.max(0.1f, s.speed);
    float x = s.x, y = s.y, w = s.w, h = s.h, a = 1f;
    switch (s.anim) {
      case ANIM_MARQUEE_LEFT: {   // entra pela direita e sai pela esquerda, sem parar
        float span = 1f + w, d = (t * 0.12f * v) % span;
        x = 1f - d;
        break;
      }
      case ANIM_MARQUEE_RIGHT: {
        float span = 1f + w, d = (t * 0.12f * v) % span;
        x = -w + d;
        break;
      }
      case ANIM_CREDITS: {   // sobe pela tela como créditos
        float span = 1f + h, d = (t * 0.08f * v) % span;
        y = 1f - d;
        break;
      }
      case ANIM_SLIDE_IN: {
        float k = ease(Math.min(1f, t * v / 0.9f));
        x = s.x - (s.x + w + 0.02f) * (1f - k);
        break;
      }
      case ANIM_RISE_IN: {
        float k = ease(Math.min(1f, t * v / 0.9f));
        y = s.y + (1f - s.y) * (1f - k);
        a = k;
        break;
      }
      case ANIM_FADE_IN:
        a = Math.min(1f, t * v / 1.2f);
        break;
      case ANIM_PULSE:
        a = 0.6f + 0.4f * (float) Math.cos(t * v * Math.PI);
        break;
      case ANIM_ZOOM_IN: {
        float k = ease(Math.min(1f, t * v / 0.8f));
        float sc = 0.3f + 0.7f * k, cx = s.x + w / 2f, cy = s.y + h / 2f;
        w = s.w * sc; h = s.h * sc; x = cx - w / 2f; y = cy - h / 2f; a = k;
        break;
      }
      default:
        break;
    }
    return new float[]{x, y, x + w, y + h, a};
  }

  static float ease(float k) { float q = 1f - k; return 1f - q * q * q; }

  @Override
  protected void drawFilter() {
    frameW = getWidth(); frameH = getHeight();
    bg.upload(); ov.upload(); uploadSprites();
    if (vidFrame && vidSt != null) {
      vidFrame = false;
      try { vidSt.updateTexImage(); vidSt.getTransformMatrix(vidM); vidHasFrame = true; } catch (Throwable ignored) { }
    }
    GLES20.glUseProgram(program);

    squareVertex.position(SQUARE_VERTEX_DATA_POS_OFFSET);
    GLES20.glVertexAttribPointer(aPositionHandle, 3, GLES20.GL_FLOAT, false,
        SQUARE_VERTEX_DATA_STRIDE_BYTES, squareVertex);
    GLES20.glEnableVertexAttribArray(aPositionHandle);

    squareVertex.position(SQUARE_VERTEX_DATA_UV_OFFSET);
    GLES20.glVertexAttribPointer(aTextureHandle, 2, GLES20.GL_FLOAT, false,
        SQUARE_VERTEX_DATA_STRIDE_BYTES, squareVertex);
    GLES20.glEnableVertexAttribArray(aTextureHandle);

    GLES20.glUniformMatrix4fv(uMVPMatrixHandle, 1, false, MVPMatrix, 0);
    GLES20.glUniformMatrix4fv(uSTMatrixHandle, 1, false, STMatrix, 0);
    GLES20.glUniform1f(uCamH, showCamera ? 1f : 0f);
    GLES20.glUniform1f(uHasBgH, bg.has ? 1f : 0f);
    GLES20.glUniform1f(uHasOvH, ov.has ? 1f : 0f);
    boolean vid = vidOn && vidHasFrame && vidTex != -1;
    GLES20.glUniform1f(uHasVidH, vid ? 1f : 0f);
    float[] vr = vidRect;
    GLES20.glUniform4f(uVidRH, vr[0], vr[1], vr[2], vr[3]);
    GLES20.glUniformMatrix4fv(uVidMH, 1, false, vidM, 0);

    long now = SystemClock.uptimeMillis();
    Sprite[] sp = sprites;
    for (int i = 0; i < MAX_SPRITES; i++) {
      if (i < sp.length && spTex[i].has) {
        float[] r = animate(sp[i], now);
        GLES20.glUniform4f(uSpRH[i], r[0], r[1], r[2], r[3]);
        GLES20.glUniform1f(uSpAH[i], r[4]);
      } else {
        GLES20.glUniform4f(uSpRH[i], -2f, -2f, -1f, -1f);
        GLES20.glUniform1f(uSpAH[i], 0f);
      }
    }

    bg.bind(2, uBgH);
    ov.bind(3, uOvH);
    GLES20.glUniform1i(uVidH, 4);
    GLES20.glActiveTexture(GLES20.GL_TEXTURE4);
    GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, vidTex == -1 ? 0 : vidTex);
    for (int i = 0; i < MAX_SPRITES; i++) spTex[i].bind(5 + i, uSpH[i]);

    GLES20.glUniform1i(uSamplerHandle, 0);
    GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, previousTexId);
  }

  @Override
  protected void disableResources() {
    GlUtil.disableResources(aTextureHandle, aPositionHandle);
  }

  @Override
  public void release() {
    GLES20.glDeleteProgram(program);
    bg.delete(); ov.delete();
    for (Tex t : spTex) t.delete();
    Surface s = vidSurface; vidSurface = null;
    if (s != null) { try { s.release(); } catch (Throwable ignored) { } }
    if (vidSt != null) { try { vidSt.release(); } catch (Throwable ignored) { } vidSt = null; }
    if (vidTex != -1) { GLES20.glDeleteTextures(1, new int[]{vidTex}, 0); vidTex = -1; }
  }
}
