package com.pedro.encoder.input.gl.render.filters;

import android.content.Context;
import android.opengl.GLES20;
import android.opengl.Matrix;

import com.pedro.encoder.utils.gl.GlUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Ferramentas de monitoramento só na tela (zebra, assistente de foco, cor falsa). Não vai para a gravação. */
public class AssistFilterRender extends BaseFilterRender {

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
      "uniform vec2 uTexel;\n" +
      "uniform float uZebra;\n" +
      "uniform float uZebraLevel;\n" +
      "uniform float uPeak;\n" +
      "uniform vec3 uPeakColor;\n" +
      "uniform float uFalse;\n" +
      "float L(vec2 o){return dot(texture2D(uSampler,vTextureCoord+o*uTexel).rgb,vec3(.2126,.7152,.0722));}\n" +
      "void main(){\n" +
      "  vec3 c=texture2D(uSampler,vTextureCoord).rgb;\n" +
      "  float l=dot(c,vec3(.2126,.7152,.0722));\n" +
      "  if(uFalse>.5){\n" +
      "    vec3 g=vec3(l*.6);\n" +
      "    if(l<.025) g=vec3(.45,.1,.6);\n" +
      "    else if(l<.1) g=vec3(.1,.3,.95);\n" +
      "    else if(l>.38&&l<.46) g=vec3(.2,.85,.3);\n" +
      "    else if(l>.56&&l<.64) g=vec3(1.,.55,.7);\n" +
      "    else if(l>.99) g=vec3(1.,.1,.1);\n" +
      "    else if(l>.95) g=vec3(1.,.95,.2);\n" +
      "    c=g;\n" +
      "  }\n" +
      "  if(uPeak>.5){\n" +
      "    float a=L(vec2(-1.,-1.)),b=L(vec2(0.,-1.)),cc=L(vec2(1.,-1.)),d=L(vec2(-1.,0.)),f=L(vec2(1.,0.)),g=L(vec2(-1.,1.)),h=L(vec2(0.,1.)),i=L(vec2(1.,1.));\n" +
      "    float gx=-a-2.*d-g+cc+2.*f+i; float gy=-a-2.*b-cc+g+2.*h+i;\n" +
      "    if(length(vec2(gx,gy))>.38) c=uPeakColor;\n" +
      "  }\n" +
      "  if(uZebra>.5&&l>=uZebraLevel){\n" +
      "    float s=mod(gl_FragCoord.x+gl_FragCoord.y,16.);\n" +
      "    c=s<8.?vec3(1.):c*.35;\n" +
      "  }\n" +
      "  gl_FragColor=vec4(c,1.);\n" +
      "}\n";

  private final float[] squareVertexDataFilter = {
      -1f, -1f, 0f, 0f, 0f,
      1f, -1f, 0f, 1f, 0f,
      -1f, 1f, 0f, 0f, 1f,
      1f, 1f, 0f, 1f, 1f,
  };

  private int program = -1;
  private int aPositionHandle = -1, aTextureHandle = -1, uMVPMatrixHandle = -1, uSTMatrixHandle = -1, uSamplerHandle = -1;
  private int uTexelHandle = -1, uZebraHandle = -1, uZebraLevelHandle = -1, uPeakHandle = -1, uPeakColorHandle = -1, uFalseHandle = -1;

  private volatile boolean zebra = false, peak = false, falseColor = false;
  private volatile float zebraLevel = 0.95f;
  private volatile float[] peakColor = {1f, 0.15f, 0.15f};

  public AssistFilterRender() {
    squareVertex = ByteBuffer.allocateDirect(squareVertexDataFilter.length * FLOAT_SIZE_BYTES)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer();
    squareVertex.put(squareVertexDataFilter).position(0);
    Matrix.setIdentityM(MVPMatrix, 0);
    Matrix.setIdentityM(STMatrix, 0);
  }

  public void setZebra(boolean on, float level) { zebra = on; zebraLevel = level; }
  public void setPeaking(boolean on, float r, float g, float b) { peak = on; peakColor = new float[]{r, g, b}; }
  public void setFalseColor(boolean on) { falseColor = on; }

  @Override
  protected void initGlFilter(Context context) {
    program = GlUtil.createProgram(VERTEX, FRAGMENT);
    aPositionHandle = GLES20.glGetAttribLocation(program, "aPosition");
    aTextureHandle = GLES20.glGetAttribLocation(program, "aTextureCoord");
    uMVPMatrixHandle = GLES20.glGetUniformLocation(program, "uMVPMatrix");
    uSTMatrixHandle = GLES20.glGetUniformLocation(program, "uSTMatrix");
    uSamplerHandle = GLES20.glGetUniformLocation(program, "uSampler");
    uTexelHandle = GLES20.glGetUniformLocation(program, "uTexel");
    uZebraHandle = GLES20.glGetUniformLocation(program, "uZebra");
    uZebraLevelHandle = GLES20.glGetUniformLocation(program, "uZebraLevel");
    uPeakHandle = GLES20.glGetUniformLocation(program, "uPeak");
    uPeakColorHandle = GLES20.glGetUniformLocation(program, "uPeakColor");
    uFalseHandle = GLES20.glGetUniformLocation(program, "uFalse");
  }

  @Override
  protected void drawFilter() {
    GLES20.glUseProgram(program);
    squareVertex.position(SQUARE_VERTEX_DATA_POS_OFFSET);
    GLES20.glVertexAttribPointer(aPositionHandle, 3, GLES20.GL_FLOAT, false, SQUARE_VERTEX_DATA_STRIDE_BYTES, squareVertex);
    GLES20.glEnableVertexAttribArray(aPositionHandle);
    squareVertex.position(SQUARE_VERTEX_DATA_UV_OFFSET);
    GLES20.glVertexAttribPointer(aTextureHandle, 2, GLES20.GL_FLOAT, false, SQUARE_VERTEX_DATA_STRIDE_BYTES, squareVertex);
    GLES20.glEnableVertexAttribArray(aTextureHandle);
    GLES20.glUniformMatrix4fv(uMVPMatrixHandle, 1, false, MVPMatrix, 0);
    GLES20.glUniformMatrix4fv(uSTMatrixHandle, 1, false, STMatrix, 0);
    int w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
    GLES20.glUniform2f(uTexelHandle, 1f / w, 1f / h);
    GLES20.glUniform1f(uZebraHandle, zebra ? 1f : 0f);
    GLES20.glUniform1f(uZebraLevelHandle, zebraLevel);
    GLES20.glUniform1f(uPeakHandle, peak ? 1f : 0f);
    float[] pc = peakColor;
    GLES20.glUniform3f(uPeakColorHandle, pc[0], pc[1], pc[2]);
    GLES20.glUniform1f(uFalseHandle, falseColor ? 1f : 0f);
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
  }
}
