import java.awt.Component;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.Window;
import java.lang.instrument.Instrumentation;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.FutureTask;
import java.util.stream.Stream;

public final class FirstScreen {
  private static final String LAYER = "org.jetbrains.skiko.SkiaLayer";
  private static final long PAUSE_MILLIS = 100;

  private FirstScreen() {}

  public static void premain(String signalDirectory, Instrumentation instrumentation) {
    Thread watcher = new Thread(() -> watch(Path.of(signalDirectory), instrumentation), "first-screen");
    watcher.setDaemon(true);
    watcher.start();
  }

  private static void watch(Path signalDirectory, Instrumentation instrumentation) {
    try {
      awaitFirstScreen(awaitLayerType(instrumentation));
      Files.createFile(signalDirectory.resolve("first-screen"));
      awaitFile(signalDirectory.resolve("end"));
      System.exit(0);
    } catch (Exception failure) {
      System.err.println("the check could not look at the app's first screen");
      failure.printStackTrace();
    }
  }

  private static Class<?> awaitLayerType(Instrumentation instrumentation) throws InterruptedException {
    while (true) {
      Optional<Class<?>> loaded = Stream.<Class<?>>of(instrumentation.getAllLoadedClasses())
          .filter(type -> type.getName().equals(LAYER))
          .findFirst();
      if (loaded.isPresent()) return loaded.get();
      Thread.sleep(PAUSE_MILLIS);
    }
  }

  private static void awaitFirstScreen(Class<?> layerType) throws Exception {
    while (true) {
      FutureTask<Boolean> look = new FutureTask<>(() -> anyWindowShowsADrawing(layerType));
      EventQueue.invokeLater(look);
      if (look.get()) return;
      Thread.sleep(PAUSE_MILLIS);
    }
  }

  private static void awaitFile(Path file) throws InterruptedException {
    while (Files.notExists(file)) Thread.sleep(PAUSE_MILLIS);
  }

  private static boolean anyWindowShowsADrawing(Class<?> layerType) throws Exception {
    for (Window window : Window.getWindows()) {
      if (window.isShowing() && holdsADrawing(window, layerType)) return true;
    }
    return false;
  }

  private static boolean holdsADrawing(Component component, Class<?> layerType) throws Exception {
    if (layerType.isInstance(component)) return isDrawn(component, layerType);
    if (component instanceof Container container) {
      for (Component child : container.getComponents()) {
        if (holdsADrawing(child, layerType)) return true;
      }
    }
    return false;
  }

  private static boolean isDrawn(Component layer, Class<?> layerType) throws Exception {
    try (AutoCloseable bitmap = (AutoCloseable) layerType.getMethod("screenshot").invoke(layer)) {
      return bitmap != null && pixelsUnlessWithoutSize(bitmap).filter(FirstScreen::hasTwoColours).isPresent();
    }
  }

  private static Optional<byte[]> pixelsUnlessWithoutSize(Object bitmap) throws ReflectiveOperationException {
    Class<?> type = bitmap.getClass();
    Object info = type.getMethod("getImageInfo").invoke(bitmap);
    Object rowBytes = type.getMethod("getRowBytes").invoke(bitmap);
    Object pixels = type.getMethod("readPixels", info.getClass(), int.class, int.class, int.class)
        .invoke(bitmap, info, rowBytes, 0, 0);
    return Optional.ofNullable((byte[]) pixels);
  }

  private static boolean hasTwoColours(byte[] pixels) {
    int[] colours = new int[pixels.length / Integer.BYTES];
    ByteBuffer.wrap(pixels).asIntBuffer().get(colours);
    return Arrays.stream(colours).anyMatch(colour -> colour != colours[0]);
  }
}
