package com.cinecam.app;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;

/** Lê arquivos .cube (LUT 3D) e monta a textura RGBA (largura n*n, altura n). */
public final class Lut {
  public final int size;
  public final byte[] rgba;

  private Lut(int size, byte[] rgba) { this.size = size; this.rgba = rgba; }

  public static Lut parse(String text) throws IOException {
    int n = 0;
    ArrayList<float[]> rows = new ArrayList<>();
    BufferedReader r = new BufferedReader(new StringReader(text));
    String line;
    while ((line = r.readLine()) != null) {
      String l = line.trim();
      if (l.isEmpty() || l.startsWith("#")) continue;
      String[] p = l.split("\\s+");
      String k = p[0].toUpperCase();
      if (k.equals("LUT_3D_SIZE")) { n = Integer.parseInt(p[1]); continue; }
      if (k.equals("LUT_1D_SIZE")) throw new IOException("LUT 1D não é suportada. Use uma LUT 3D.");
      if (Character.isLetter(k.charAt(0))) continue;
      if (p.length >= 3) {
        try {
          rows.add(new float[]{Float.parseFloat(p[0]), Float.parseFloat(p[1]), Float.parseFloat(p[2])});
        } catch (NumberFormatException ignored) { }
      }
    }
    if (n < 2 || rows.size() < n * n * n) throw new IOException("Arquivo .cube inválido ou incompleto.");
    if (n > 64) throw new IOException("LUT muito grande (" + n + " pontos). Use uma de 33 ou 64 pontos.");
    byte[] out = new byte[n * n * n * 4];
    for (int b = 0; b < n; b++)
      for (int g = 0; g < n; g++)
        for (int rr = 0; rr < n; rr++) {
          float[] v = rows.get(rr + g * n + b * n * n);
          int o = (g * n * n + b * n + rr) * 4;
          for (int c = 0; c < 3; c++) {
            float f = Math.max(0f, Math.min(1f, v[c]));
            out[o + c] = (byte) Math.round(f * 255f);
          }
          out[o + 3] = (byte) 255;
        }
    return new Lut(n, out);
  }
}
