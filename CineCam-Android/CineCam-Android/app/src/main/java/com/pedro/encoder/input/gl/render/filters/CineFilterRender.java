package com.pedro.encoder.input.gl.render.filters;

import android.content.Context;
import android.opengl.GLES20;
import android.opengl.Matrix;

import com.pedro.encoder.utils.gl.GlUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Filtro principal do JDCamera (vai para a gravação e para a live):
 * balanço de branco fino, tom (verde/magenta), perfil de cor, looks prontos,
 * LUT 3D (.cube) com intensidade e desfoque de fundo cinematográfico (simulado, com ponto de foco).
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
      "uniform float uTint;\n" +
      "uniform float uProfile;\n" +
      "uniform float uBlur;\n" +
      "uniform vec2 uFocus;\n" +
      "uniform float uRadius;\n" +
      "uniform vec2 uTexel;\n" +
      "uniform vec3 uWB;\n" +
      "uniform float uCSpace;\n" +
      "uniform float uTaps;\n" +
      "float lu(vec3 c){return dot(c,vec3(.2126,.7152,.0722));}\n" +
      "vec3 sat(vec3 c,float s){return mix(vec3(lu(c)),c,s);}\n" +
      "vec3 sc(vec3 c,float k){return mix(c,c*c*(3.-2.*c),k);}\n" +
      "vec3 lut(vec3 c){float n=uLutN;float b=c.b*(n-1.);float b0=floor(b);float b1=min(b0+1.,n-1.);float f=b-b0;" +
      "float r=c.r*(n-1.)+.5;float y=(c.g*(n-1.)+.5)/n;" +
      "vec3 a=texture2D(uLut,vec2((b0*n+r)/(n*n),y)).rgb;vec3 d=texture2D(uLut,vec2((b1*n+r)/(n*n),y)).rgb;return mix(a,d,f);}\n" +
      "vec3 src(){\n" +
      "  vec3 c=texture2D(uSampler,vTextureCoord).rgb;\n" +
      "  if(uBlur<.01) return c;\n" +
      "  vec2 d=vTextureCoord-uFocus; d.x*=uTexel.y/uTexel.x;\n" +
      "  float m=smoothstep(uRadius*.85,uRadius+.38,length(d)); m=m*m*(3.-2.*m);\n" +
      "  if(m<.01) return c;\n" +
      "  float rad=uBlur*m*.032;\n" +
      "  vec2 asp=vec2(uTexel.x/uTexel.y,1.);\n" +
      "  vec3 acc=vec3(0.); float wsum=0.;\n" +
      "  for(int i=0;i<48;i++){\n" +
      "    float fi=float(i)+.5;\n" +
      "    if(fi>uTaps) break;\n" +
      "    float ang=fi*2.39996;\n" +
      "    float rr=sqrt(fi/uTaps)*rad;\n" +
      "    vec3 s=texture2D(uSampler,vTextureCoord+vec2(cos(ang),sin(ang))*rr*asp).rgb;\n" +
      "    float l=lu(s);\n" +
      "    float w=1.+10.*l*l*l*l;\n" +
      "    acc+=s*s*w; wsum+=w;\n" +
      "  }\n" +
      "  return mix(c,sqrt(acc/wsum),smoothstep(0.,.3,m));\n" +
      "}\n" +
      "void main(){\n" +
      "  vec3 c=src();\n" +
      "  c*=uWB;\n" +
      "  c*=vec3(1.+uTint*.5,1.-uTint,1.+uTint*.5);\n" +
      "  if(uProfile>.5&&uProfile<1.5){c=sat(.06+c*.9,.82);}\n" +
      "  else if(uProfile>1.5){c=sat(sc(c,.2),1.18);}\n" +
      "  c=clamp(c,0.,1.);\n" +
      "  if(uCSpace>.5){vec3 L=pow(c,vec3(2.2));\n" +
      "    if(uCSpace<1.5){vec3 hs=sqrt(3.*L);vec3 hl=.17883277*log(max(12.*L-.28466892,1e-4))+.55991073;c=mix(hs,hl,step(1./12.,L));c=sat(c,.92);}\n" +
      "    else{c=.529136*(log(10.1596*L+1.)/2.302585)+.0730597;c=sat(c,.78);}\n" +
      "    c=clamp(c,0.,1.);}\n" +
      "  vec3 o=c;float l=lu(c);\n" +
      "  if(uLook>.5&&uLook<1.5){o=sat(sc(c,.35),.9);o+=vec3(-.03,.015,.05)*(1.-l)+vec3(.06,.02,-.05)*l;}\n" +
      "  else if(uLook>1.5&&uLook<2.5){o=sat(sc(c*.92+.04,.25)*vec3(1.06,1.,.9),.85);}\n" +
      "  else if(uLook>2.5&&uLook<3.5){o=vec3(lu(sc(c,.45)));}\n" +
      "  else if(uLook>3.5&&uLook<4.5){o=sc(sat(c,.6)*vec3(.88,.97,1.12),.2);}\n" +
      "  else if(uLook>4.5&&uLook<5.5){o=sat(.12+c*.76,.7);}\n" +
      "  else if(uLook>5.5&&uLook<6.5){o=sat(sc(c,.3),1.35);}\n" +
      "  else if(uLook>6.5&&uLook<7.5){o=sc(mix(c,vec3(l),.5),.6);}\n" +
      "  else if(uLook>7.5&&uLook<8.5){o=sat(sc(c,.25),.95)*vec3(1.04,1.,.96);o+=vec3(.02,.0,-.02)*(1.-l);}\n" +
      "  else if(uLook>99.){o=lut(c);}\n" +
      "  gl_FragColor=vec4(mix(c,clamp(o,0.,1.),uAmt),1.);\n" +
      "}\n";

  private final float[] squareVertexDataFilter = {
      -1f, -1f, 0f, 0f, 0f,
      1f, -1f, 0f, 1f, 0f,
      -1f, 1f, 0f, 0f, 1f,
      1f, 1f, 0f, 1f, 1f,
  };

  private int program = -1;
  private int aPositionHandle = -1, aTextureHandle = -1, uMVPMatrixHandle = -1, uSTMatrixHandle = -1, uSamplerHandle = -1;
  private int uLutHandle = -1, uLutNHandle = -1, uLookHandle = -1, uAmtHandle = -1, uTintHandle = -1, uProfileHandle = -1;
  private int uBlurHandle = -1, uFocusHandle = -1, uRadiusHandle = -1, uTexelHandle = -1, uWBHandle = -1;
  private volatile float wbR = 1f, wbG = 1f, wbB = 1f;

  private volatile float cspace = 0f;
  private int uCSpaceHandle = -1, uTapsHandle = -1;
  private volatile float taps = 48f;
  private volatile float look = 0f, amount = 1f, tint = 0f, profile = 0f, blur = 0f, radius = 0.18f, focusX = 0.5f, focusY = 0.5f;
  private volatile byte[] pendingLut = null;
  private volatile int pendingN = 0;
  private volatile boolean useLut = false;
  private int lutTex = -1;
  private int lutN = 2;

  public CineFilterRender() {
    squareVertex = ByteBuffer.allocateDirect(squareVertexDataFilter.length * FLOAT_SIZE_BYTES)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer();
    squareVertex.put(squareVertexDataFilter).position(0);
    Matrix.setIdentityM(MVPMatrix, 0);
    Matrix.setIdentityM(STMatrix, 0);
  }

  /** 0 = natural, 1..8 = looks prontos. Desliga a LUT. */
  public void setLook(int index) { look = index; useLut = false; }
  public void setAmount(float a) { amount = clamp01(a); }
  /** -1..1 (negativo = mais verde, positivo = mais magenta). */
  public void setTint(float t) { tint = Math.max(-1f, Math.min(1f, t)) * 0.12f; }
  /** 0 = natural, 1 = flat (para colorir), 2 = vivo. */
  public void setProfile(int p) { profile = p; }
  /** 0 = Rec.709, 1 = HLG (curva BT.2100 em 8 bits), 2 = C-Log. */
  public void setColorSpace(int s) { cspace = s; }
  /** amostras do desfoque (menos = mais leve para 60 fps / 4K). */
  public void setBlurQuality(int n) { taps = Math.max(8, Math.min(48, n)); }
  /** 0..1 intensidade do desfoque de fundo. */
  public void setBlur(float b) { blur = clamp01(b); }
  /** raio da área nítida, 0.05..0.6 */
  public void setFocusRadius(float r) { radius = Math.max(0.05f, Math.min(0.6f, r)); }
  /** ponto de foco em coordenadas da textura (0..1). */
  public void setFocusPoint(float x, float y) { focusX = clamp01(x); focusY = clamp01(y); }
  /** multiplicadores de balanço de branco fino (1,1,1 = neutro). */
  public void setWhiteBalance(float r, float g, float b) { wbR = r; wbG = g; wbB = b; }

  /** data = RGBA, largura n*n, altura n. Liga a LUT. */
  public void setLut(byte[] data, int n) { pendingN = n; pendingLut = data; useLut = true; }

  private static float clamp01(float v) { return Math.max(0f, Math.min(1f, v)); }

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
    uTintHandle = GLES20.glGetUniformLocation(program, "uTint");
    uProfileHandle = GLES20.glGetUniformLocation(program, "uProfile");
    uBlurHandle = GLES20.glGetUniformLocation(program, "uBlur");
    uFocusHandle = GLES20.glGetUniformLocation(program, "uFocus");
    uRadiusHandle = GLES20.glGetUniformLocation(program, "uRadius");
    uTexelHandle = GLES20.glGetUniformLocation(program, "uTexel");
    uWBHandle = GLES20.glGetUniformLocation(program, "uWB");
    uCSpaceHandle = GLES20.glGetUniformLocation(program, "uCSpace");
    uTapsHandle = GLES20.glGetUniformLocation(program, "uTaps");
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
    GLES20.glUniform1f(uTintHandle, tint);
    GLES20.glUniform1f(uProfileHandle, profile);
    GLES20.glUniform1f(uCSpaceHandle, cspace);
    GLES20.glUniform1f(uTapsHandle, taps);
    GLES20.glUniform1f(uBlurHandle, blur);
    GLES20.glUniform2f(uFocusHandle, focusX, focusY);
    GLES20.glUniform1f(uRadiusHandle, radius);
    int w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
    GLES20.glUniform2f(uTexelHandle, 1f / w, 1f / h);
    GLES20.glUniform3f(uWBHandle, wbR, wbG, wbB);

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
