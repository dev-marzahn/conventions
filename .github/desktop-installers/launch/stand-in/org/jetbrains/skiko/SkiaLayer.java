package org.jetbrains.skiko;

import java.awt.Canvas;
import java.nio.ByteBuffer;

public final class SkiaLayer extends Canvas {
  private final int[][] coloursOfEachLook;
  private int looks;

  public SkiaLayer(int[]... coloursOfEachLook) {
    this.coloursOfEachLook = coloursOfEachLook;
  }

  public Bitmap screenshot() {
    if (coloursOfEachLook.length == 0) return null;
    int look = Math.min(looks++, coloursOfEachLook.length - 1);
    return new Bitmap(coloursOfEachLook[look]);
  }

  public record ImageInfo(int width) {}

  public static final class Bitmap implements AutoCloseable {
    private final int[] colours;

    private Bitmap(int... colours) {
      this.colours = colours;
    }

    public ImageInfo getImageInfo() {
      return new ImageInfo(colours.length);
    }

    public int getRowBytes() {
      return colours.length * Integer.BYTES;
    }

    public byte[] readPixels(ImageInfo info, int rowBytes, int x, int y) {
      if (info.width() == 0) return null;
      ByteBuffer pixels = ByteBuffer.allocate(rowBytes);
      pixels.asIntBuffer().put(colours);
      return pixels.array();
    }

    @Override
    public void close() {}
  }
}
