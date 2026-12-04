package com.cinecam.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.view.Surface;

import java.io.IOException;
import java.nio.ByteBuffer;

/** Monta um vídeo de time-lapse a partir de quadros soltos (1 quadro a cada X segundos → vídeo a 30 fps). */
public final class TimelapseEncoder {
  private final MediaCodec codec;
  private final MediaMuxer muxer;
  private final Surface input;
  private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
  private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
  private final int w, h, fps;
  private int track = -1;
  private boolean muxStarted = false;
  private long outIndex = 0;

  public TimelapseEncoder(String path, int width, int height, int fps, int bitrate) throws IOException {
    this.w = Math.max(2, width & ~1);
    this.h = Math.max(2, height & ~1);
    this.fps = fps;
    MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h);
    f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
    f.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
    f.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
    f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
    codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
    codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
    input = codec.createInputSurface();
    codec.start();
    muxer = new MediaMuxer(path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
  }

  public synchronized void addFrame(Bitmap b) {
    Canvas c = input.lockHardwareCanvas();
    try {
      c.drawColor(Color.BLACK);
      float s = Math.min((float) w / b.getWidth(), (float) h / b.getHeight());
      int dw = Math.round(b.getWidth() * s), dh = Math.round(b.getHeight() * s);
      int x = (w - dw) / 2, y = (h - dh) / 2;
      c.drawBitmap(b, null, new Rect(x, y, x + dw, y + dh), paint);
    } finally {
      input.unlockCanvasAndPost(c);
    }
    drain(false);
  }

  public synchronized void finish() {
    try {
      codec.signalEndOfInputStream();
      drain(true);
    } catch (Throwable ignored) { }
    try { codec.stop(); } catch (Throwable ignored) { }
    codec.release();
    try { if (muxStarted) muxer.stop(); } catch (Throwable ignored) { }
    muxer.release();
    input.release();
  }

  private void drain(boolean end) {
    int idle = 0;
    while (true) {
      int idx = codec.dequeueOutputBuffer(info, end ? 10_000 : 0);
      if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) {
        if (!end || ++idle > 300) break;
      } else if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
        if (!muxStarted) {
          track = muxer.addTrack(codec.getOutputFormat());
          muxer.start();
          muxStarted = true;
        }
      } else if (idx >= 0) {
        idle = 0;
        ByteBuffer bb = codec.getOutputBuffer(idx);
        if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0;
        if (info.size > 0 && muxStarted && bb != null) {
          info.presentationTimeUs = outIndex++ * 1_000_000L / fps;
          bb.position(info.offset);
          bb.limit(info.offset + info.size);
          muxer.writeSampleData(track, bb, info);
        }
        codec.releaseOutputBuffer(idx, false);
        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
      }
    }
  }
}
