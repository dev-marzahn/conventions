import java.awt.EventQueue;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.swing.JFrame;
import org.jetbrains.skiko.SkiaLayer;

public final class StandIn {
  private static final int WHITE = 0xFFFFFFFF;
  private static final int BLACK = 0xFF000000;
  private static final int[] PICTURE = {WHITE, BLACK};
  private static final int[] ONE_COLOUR = {WHITE, WHITE};
  private static final int[] WITHOUT_A_SIZE = {};
  private static final int[] UNREADABLE = null;
  private static final Pattern SIGNAL_DIRECTORY = Pattern.compile("-javaagent:\"[^\"]*\"=\"([^\"]*)\"");
  private static final long PAUSE_MILLIS = 50;

  private StandIn() {}

  public static void main(String[] arguments) throws Exception {
    System.out.println("the stand-in started");
    requireEmptyHome();
    switch (arguments[0]) {
      case "draws" -> show(PICTURE);
      case "draws-nothing" -> show();
      case "draws-one-colour" -> show(ONE_COLOUR);
      case "draws-once-it-has-a-size" -> show(WITHOUT_A_SIZE, PICTURE);
      case "draws-unreadably" -> show(UNREADABLE, PICTURE);
      case "throws" -> {
        show();
        EventQueue.invokeLater(() -> { throw new IllegalStateException("planted while drawing"); });
      }
      case "throws-after-the-first-screen" -> {
        show(PICTURE);
        awaitFirstScreenIsSeen();
        throw new IllegalStateException("planted after drawing");
      }
      case "logs" -> {
        System.err.println(System.getenv("LOGGED"));
        show(PICTURE);
      }
      case "exits" -> System.exit(7);
      case "exits-after-the-first-screen" -> {
        show(PICTURE);
        awaitFirstScreenIsSeen();
        System.exit(8);
      }
      case "never-ends" -> {
        Runtime.getRuntime().addShutdownHook(new Thread(StandIn::saveForever));
        show(PICTURE);
      }
      case "leaves-a-process" -> {
        new ProcessBuilder("sleep", System.getenv("LEFT_SECONDS")).start();
        show(PICTURE);
      }
      default -> throw new IllegalArgumentException(arguments[0]);
    }
  }

  private static void requireEmptyHome() throws IOException {
    Path home = Path.of(System.getProperty("user.home"));
    try (Stream<Path> files = Files.walk(home)) {
      if (!home.equals(Path.of(System.getenv("HOME"))) || files.anyMatch(Files::isRegularFile)) {
        throw new IllegalStateException("not an empty home: " + home);
      }
    }
  }

  private static void show(int[]... coloursOfEachLook) {
    EventQueue.invokeLater(() -> {
      JFrame window = new JFrame("Stand In");
      window.add(new SkiaLayer(coloursOfEachLook));
      window.setSize(200, 100);
      window.setVisible(true);
    });
  }

  private static void awaitFirstScreenIsSeen() throws InterruptedException {
    Matcher options = SIGNAL_DIRECTORY.matcher(System.getenv("JAVA_TOOL_OPTIONS"));
    if (!options.find()) throw new IllegalStateException("no signal directory in JAVA_TOOL_OPTIONS");
    Path firstScreen = Path.of(options.group(1), "first-screen");
    while (Files.notExists(firstScreen)) Thread.sleep(PAUSE_MILLIS);
  }

  private static void saveForever() {
    try {
      Thread.sleep(Long.MAX_VALUE);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    }
  }
}
