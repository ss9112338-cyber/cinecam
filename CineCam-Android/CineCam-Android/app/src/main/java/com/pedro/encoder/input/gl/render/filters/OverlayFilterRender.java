package com.pedro.encoder.input.gl.render.filters;

import android.content.Context;
import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.opengl.Matrix;

import com.pedro.encoder.utils.gl.GlUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Camada de cena do estúdio ao vivo (estilo OBS): desenha por cima da câmera
 * uma imagem com textos, logos e capa já montados. Também pode esconder a câmera (cena de capa).
 */
public class OverlayFilterRender extends BaseFilterRender {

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
      "precision mediump float;\n" +
      "varying vec2 vTextureCoord;\n" +
      "uniform sampler2D uSampler;\n" +
      "uniform sampler2D uOv;\n" +
      "uniform float uHasOv;\n" +
      "uniform float uCam;\n" +
      "void main(){\n" +
      "  vec3 c = uCam > .5 ? texture2D(uSampler, vTextureCoord).rgb : vec3(0.);\n" +
      "  if (uHasOv > .5) {\n" +
      "    vec4 o = texture2D(uOv, vec2(vTextureCoord.x, 1. - vTextureCoord.y));\n" +
      "    c = c * (1. - o.a) + o.rgb;\n" +
      "  }\n" +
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
  private int uOvHandle = -1, uHasOvHandle = -1, uCamHandle = -1;
  private int ovTex = -1;
  private volatile Bitmap pending = null;
  private volatile boolean clearPending = false;
  private volatile boolean showCamera = true;
  private boolean hasOverlay = false;
  private volatile int frameW = 0, frameH = 0;

  public OverlayFilterRender() {
    squareVertex = ByteBuffer.allocateDirect(squareVertexDataFilter.length * FLOAT_SIZE_BYTES)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer();
    squareVertex.put(squareVertexDataFilter).position(0);
    Matrix.setIdentityM(MVPMatrix, 0);
    Matrix.setIdentityM(STMatrix, 0);
  }

  /** Imagem da cena (ARGB, mesmo formato do quadro). null = sem camada. */
  public void setOverlay(Bitmap b, boolean camera) {
    showCamera = camera;
    if (b == null) { clearPending = true; pending = null; }
    else { clearPending = false; pending = b; }
  }

  /** Tamanho real do quadro que passa pelo filtro (0 até o primeiro desenho). */
  public int getFrameWidth() { return frameW; }
  public int getFrameHeight() { return frameH; }

  @Override
  protected void initGlFilter(Context context) {
    program = GlUtil.createProgram(VERTEX, FRAGMENT);
    aPositionHandle = GLES20.glGetAttribLocation(program, "aPosition");
    aTextureHandle = GLES20.glGetAttribLocation(program, "aTextureCoord");
    uMVPMatrixHandle = GLES20.glGetUniformLocation(program, "uMVPMatrix");
    uSTMatrixHandle = GLES20.glGetUniformLocation(program, "uSTMatrix");
    uSamplerHandle = GLES20.glGetUniformLocation(program, "uSampler");
    uOvHandle = GLES20.glGetUniformLocation(program, "uOv");
    uHasOvHandle = GLES20.glGetUniformLocation(program, "uHasOv");
    uCamHandle = GLES20.glGetUniformLocation(program, "uCam");
  }

  private void uploadIfNeeded() {
    if (clearPending) { clearPending = false; hasOverlay = false; }
    Bitmap b = pending;
    if (b == null) return;
    pending = null;
    if (b.isRecycled()) return;
    if (ovTex == -1) {
      int[] t = new int[1];
      GLES20.glGenTextures(1, t, 0);
      ovTex = t[0];
    }
    GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ovTex);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0);
    hasOverlay = true;
  }

  @Override
  protected void drawFilter() {
    frameW = getWidth(); frameH = getHeight();
    uploadIfNeeded();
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
    GLES20.glUniform1f(uHasOvHandle, hasOverlay && ovTex != -1 ? 1f : 0f);
    GLES20.glUniform1f(uCamHandle, showCamera ? 1f : 0f);

    GLES20.glUniform1i(uOvHandle, 2);
    GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ovTex == -1 ? 0 : ovTex);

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
    if (ovTex != -1) {
      GLES20.glDeleteTextures(1, new int[]{ovTex}, 0);
      ovTex = -1;
    }
  }
}
