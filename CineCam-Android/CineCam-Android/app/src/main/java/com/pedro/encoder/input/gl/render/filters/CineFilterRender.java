package com.pedro.encoder.input.gl.render.filters;

import android.content.Context;
import android.opengl.GLES20;
import android.opengl.Matrix;

import com.pedro.encoder.utils.gl.GlUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Filtro do CineCam: looks de cor prontos + LUT 3D (.cube) com intensidade.
 * Fica no mesmo pacote dos filtros do RootEncoder para usar os campos internos de BaseFilterRender.
 */
public class CineFilterRender extends BaseFilterRender {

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
      "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\n" +
      "varying vec2 vTextureCoord;\n" +
      "uniform sampler2D uSampler;\n" +
      "uniform sampler2D uLut;\n" +
      "uniform float uLutN;\n" +
      "uniform float uLook;\n" +
      "uniform float uAmt;\n" +
      "float lu(vec3 c){return dot(c,vec3(.2126,.7152,.0722));}\n" +
      "vec3 sat(vec3 c,float s){return mix(vec3(lu(c)),c,s);}\n" +
      "vec3 sc(vec3 c,float k){return mix(c,c*c*(3.-2.*c),k);}\n" +
      "vec3 lut(vec3 c){float n=uLutN;float b=c.b*(n-1.);float b0=floor(b);float b1=min(b0+1.,n-1.);float f=b-b0;" +
      "float r=c.r*(n-1.)+.5;float y=(c.g*(n-1.)+.5)/n;" +
      "vec3 a=texture2D(uLut,vec2((b0*n+r)/(n*n),y)).rgb;vec3 d=texture2D(uLut,vec2((b1*n+r)/(n*n),y)).rgb;return mix(a,d,f);}\n" +
      "void main(){\n" +
      "  vec3 c=texture2D(uSampler,vTextureCoord).rgb;vec3 o=c;float l=lu(c);\n" +
      "  if(uLook>.5&&uLook<1.5){o=sat(sc(c,.35),.9);o+=vec3(-.03,.015,.05)*(1.-l)+vec3(.06,.02,-.05)*l;}\n" +
      "  else if(uLook>1.5&&uLook<2.5){o=sat(sc(c*.92+.04,.25)*vec3(1.06,1.,.9),.85);}\n" +
      "  else if(uLook>2.5&&uLook<3.5){o=vec3(lu(sc(c,.45)));}\n" +
      "  else if(uLook>3.5&&uLook<4.5){o=sc(sat(c,.6)*vec3(.88,.97,1.12),.2);}\n" +
      "  else if(uLook>4.5&&uLook<5.5){o=sat(.12+c*.76,.7);}\n" +
      "  else if(uLook>5.5&&uLook<6.5){o=sat(sc(c,.3),1.35);}\n" +
      "  else if(uLook>6.5&&uLook<7.5){o=sc(mix(c,vec3(l),.5),.6);}\n" +
      "  else if(uLook>99.){o=lut(clamp(c,0.,1.));}\n" +
      "  gl_FragColor=vec4(mix(c,clamp(o,0.,1.),uAmt),1.);\n" +
      "}\n";

  private final float[] squareVertexDataFilter = {
      -1f, -1f, 0f, 0f, 0f,
      1f, -1f, 0f, 1f, 0f,
      -1f, 1f, 0f, 0f, 1f,
      1f, 1f, 0f, 1f, 1f,
  };

  private int program = -1;
  private int aPositionHandle = -1;
  private int aTextureHandle = -1;
  private int uMVPMatrixHandle = -1;
  private int uSTMatrixHandle = -1;
  private int uSamplerHandle = -1;
  private int uLutHandle = -1;
  private int uLutNHandle = -1;
  private int uLookHandle = -1;
  private int uAmtHandle = -1;

  private volatile float look = 0f;
  private volatile float amount = 1f;
  private volatile byte[] pendingLut = null;
  private volatile int pendingN = 0;
  private int lutTex = -1;
  private int lutN = 2;
  private volatile boolean useLut = false;

  public CineFilterRender() {
    squareVertex = ByteBuffer.allocateDirect(squareVertexDataFilter.length * FLOAT_SIZE_BYTES)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer();
    squareVertex.put(squareVertexDataFilter).position(0);
    Matrix.setIdentityM(MVPMatrix, 0);
    Matrix.setIdentityM(STMatrix, 0);
  }

  /** 0 = natural, 1..7 = looks prontos. Desliga a LUT. */
  public void setLook(int index) { look = index; useLut = false; }

  public void setAmount(float a) { amount = Math.max(0f, Math.min(1f, a)); }

  /** data = RGBA, largura n*n, altura n. Liga a LUT. */
  public void setLut(byte[] data, int n) { pendingN = n; pendingLut = data; useLut = true; }

  @Override
  protected void initGlFilter(Context context) {
    program = GlUtil.createProgram(VERTEX, FRAGMENT);
    aPositionHandle = GLES20.glGetAttribLocation(program, "aPosition");
    aTextureHandle = GLES20.glGetAttribLocation(program, "aTextureCoord");
    uMVPMatrixHandle = GLES20.glGetUniformLocation(program, "uMVPMatrix");
    uSTMatrixHandle = GLES20.glGetUniformLocation(program, "uSTMatrix");
    uSamplerHandle = GLES20.glGetUniformLocation(program, "uSampler");
    uLutHandle = GLES20.glGetUniformLocation(program, "uLut");
    uLutNHandle = GLES20.glGetUniformLocation(program, "uLutN");
    uLookHandle = GLES20.glGetUniformLocation(program, "uLook");
    uAmtHandle = GLES20.glGetUniformLocation(program, "uAmt");
  }

  private void uploadLutIfNeeded() {
    byte[] data = pendingLut;
    if (data == null) return;
    int n = pendingN;
    pendingLut = null;
    if (lutTex == -1) {
      int[] t = new int[1];
      GLES20.glGenTextures(1, t, 0);
      lutTex = t[0];
    }
    GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTex);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
    ByteBuffer buf = ByteBuffer.allocateDirect(data.length).order(ByteOrder.nativeOrder());
    buf.put(data).position(0);
    GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
    GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, n * n, n, 0,
        GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf);
    lutN = n;
  }

  @Override
  protected void drawFilter() {
    uploadLutIfNeeded();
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

    boolean lutReady = useLut && lutTex != -1;
    GLES20.glUniform1f(uLookHandle, lutReady ? 100f : (useLut ? 0f : look));
    GLES20.glUniform1f(uAmtHandle, amount);
    GLES20.glUniform1f(uLutNHandle, (float) lutN);

    GLES20.glUniform1i(uLutHandle, 1);
    GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTex == -1 ? 0 : lutTex);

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
    if (lutTex != -1) {
      GLES20.glDeleteTextures(1, new int[]{lutTex}, 0);
      lutTex = -1;
    }
  }
}
