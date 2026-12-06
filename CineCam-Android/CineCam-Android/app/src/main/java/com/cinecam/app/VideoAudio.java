package com.cinecam.app;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.SystemClock;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Som do vídeo da cena direto na live (sem passar pelo alto-falante e pelo microfone).
 * Decodifica o áudio do arquivo no ritmo do relógio e entrega em PCM 16 bits no mesmo
 * formato do microfone da live, para ser misturado (ou substituir o microfone).
 */
public class VideoAudio implements Runnable {
  final Context ctx;
  final Uri uri;
  final int outSr, outCh;
  volatile boolean running = true;
  volatile float volume = 1f;
  Thread thread;

  // fila curta: o som fica no máximo ~0,25 s à frente, para não descolar da imagem
  final short[] ring;
  int rp = 0, wp = 0, count = 0;
  final Object lock = new Object();
  long startMs = 0, producedFrames = 0;

  VideoAudio(Context ctx, Uri uri, int sampleRate, int channels) {
    this.ctx = ctx; this.uri = uri; this.outSr = sampleRate; this.outCh = channels;
    ring = new short[Math.max(4096, sampleRate * channels / 4)];
  }

  void start() {
    startMs = SystemClock.uptimeMillis();
    thread = new Thread(this, "jd-video-audio");
    thread.start();
  }

  void stop() {
    running = false;
    synchronized (lock) { lock.notifyAll(); }
  }

  /** Lê n amostras (já intercaladas por canal). Falta de som vira silêncio. */
  int read(short[] dst, int n) {
    synchronized (lock) {
      int k = Math.min(n, count);
      for (int i = 0; i < k; i++) { dst[i] = ring[rp]; rp = (rp + 1) % ring.length; }
      count -= k;
      for (int i = k; i < n; i++) dst[i] = 0;
      return k;
    }
  }

  void write(short[] src, int n) {
    // segue o relógio: não deixa o som correr na frente da imagem
    long ahead = (long) (outSr * 0.12);
    while (running) {
      long elapsedFrames = (SystemClock.uptimeMillis() - startMs) * outSr / 1000;
      if (producedFrames <= elapsedFrames + ahead) break;
      try { Thread.sleep(5); } catch (InterruptedException e) { return; }
    }
    synchronized (lock) {
      for (int i = 0; i < n; i++) {
        if (count == ring.length) { rp = (rp + 1) % ring.length; count--; }   // ninguém lendo (fora da live): descarta o mais antigo
        ring[wp] = src[i]; wp = (wp + 1) % ring.length; count++;
      }
    }
    producedFrames += n / outCh;
  }

  @Override public void run() {
    MediaExtractor ex = new MediaExtractor();
    MediaCodec dec = null;
    try {
      ex.setDataSource(ctx, uri, null);
      int track = -1;
      MediaFormat fmt = null;
      for (int i = 0; i < ex.getTrackCount(); i++) {
        MediaFormat f = ex.getTrackFormat(i);
        String mime = f.getString(MediaFormat.KEY_MIME);
        if (mime != null && mime.startsWith("audio/")) { track = i; fmt = f; break; }
      }
      if (track < 0) return;   // vídeo sem som
      ex.selectTrack(track);
      dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
      dec.configure(fmt, null, null, 0);
      dec.start();
      int srcSr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
      int srcCh = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
      boolean isFloat = false;
      MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
      boolean inDone = false;
      double pos = 0;
      float[] prev = new float[8];
      short[] out = new short[16384];
      while (running) {
        if (!inDone) {
          int ii = dec.dequeueInputBuffer(10_000);
          if (ii >= 0) {
            ByteBuffer ib = dec.getInputBuffer(ii);
            int sz = ex.readSampleData(ib, 0);
            if (sz < 0) { dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true; }
            else { dec.queueInputBuffer(ii, 0, sz, ex.getSampleTime(), 0); ex.advance(); }
          }
        }
        int oi = dec.dequeueOutputBuffer(info, 10_000);
        if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
          MediaFormat of = dec.getOutputFormat();
          if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) srcSr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
          if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) srcCh = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
          if (of.containsKey("pcm-encoding")) isFloat = of.getInteger("pcm-encoding") == 4;   // AudioFormat.ENCODING_PCM_FLOAT
          continue;
        }
        if (oi < 0) continue;
        ByteBuffer ob = dec.getOutputBuffer(oi);
        if (ob != null && info.size > 0) {
          ob.position(info.offset); ob.limit(info.offset + info.size);
          ob = ob.slice().order(ByteOrder.LITTLE_ENDIAN);
          int ch = Math.max(1, Math.min(8, srcCh));
          int frames = info.size / ((isFloat ? 4 : 2) * ch);
          float[] in = new float[frames * ch];
          for (int i = 0; i < in.length; i++) in[i] = isFloat ? ob.getFloat(i * 4) * 32767f : ob.getShort(i * 2);
          // troca de taxa (ex.: 44,1 kHz → 48 kHz) e de canais, por interpolação linear
          double step = (double) srcSr / outSr;
          int n = 0;
          while (pos < frames - 1) {
            int i0 = (int) Math.floor(pos);
            float frac = (float) (pos - i0);
            for (int c = 0; c < outCh; c++) {
              float s0 = i0 < 0 ? prev[pick(c, ch)] : sample(in, i0, c, ch, outCh);
              float s1 = sample(in, i0 + 1, c, ch, outCh);
              float v = (s0 + (s1 - s0) * frac) * volume;
              if (n >= out.length) { write(out, n); n = 0; }
              out[n++] = (short) Math.max(-32768, Math.min(32767, Math.round(v)));
            }
            pos += step;
          }
          if (n > 0) write(out, n);
          pos -= frames;
          if (frames > 0) for (int c = 0; c < ch; c++) prev[c] = in[(frames - 1) * ch + c];
        }
        dec.releaseOutputBuffer(oi, false);
        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;   // fim do vídeo (a repetição recomeça daqui)
      }
    } catch (Throwable ignored) {
    } finally {
      if (dec != null) { try { dec.stop(); } catch (Throwable ignored) { } try { dec.release(); } catch (Throwable ignored) { } }
      try { ex.release(); } catch (Throwable ignored) { }
    }
  }

  static int pick(int c, int ch) { return Math.min(c, ch - 1); }

  /** Amostra do canal de saída c no quadro i (mono ↔ estéreo). */
  static float sample(float[] in, int i, int c, int ch, int outCh) {
    if (ch == 1) return in[i];
    if (outCh == 1) return (in[i * ch] + in[i * ch + 1]) * 0.5f;
    return in[i * ch + Math.min(c, ch - 1)];
  }
}
