import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class ProcessTree {
  private static final long PAUSE_NANOS = TimeUnit.MILLISECONDS.toNanos(100);

  private ProcessTree() {}

  public static void main(String[] arguments) throws IOException, InterruptedException {
    Path directory = Path.of(arguments[0]);
    Process program = start(arguments[1]);
    new Thread(() -> awaitTheEndOfAll(program.toHandle(), directory.resolve("kill"))).start();
    publish(program.waitFor(), directory.resolve("exit-status"));
  }

  private static Process start(String program) throws IOException {
    ProcessBuilder builder = new ProcessBuilder(program).inheritIO();
    Map<String, String> environment = builder.environment();
    environment.put("JAVA_TOOL_OPTIONS", environment.remove("APP_JAVA_TOOL_OPTIONS"));
    return builder.start();
  }

  private static void publish(int exitStatus, Path file) throws IOException {
    Path unfinished = Files.writeString(file.resolveSibling("unfinished"), Integer.toString(exitStatus));
    Files.move(unfinished, file, StandardCopyOption.ATOMIC_MOVE);
  }

  private static void awaitTheEndOfAll(ProcessHandle program, Path killRequest) {
    Set<ProcessHandle> running = Set.of(program);
    while (!running.isEmpty()) {
      running = stillRunning(running);
      if (Files.exists(killRequest)) running.forEach(ProcessHandle::destroyForcibly);
      LockSupport.parkNanos(PAUSE_NANOS);
    }
  }

  private static Set<ProcessHandle> stillRunning(Set<ProcessHandle> before) {
    return before.stream()
        .flatMap(process -> Stream.concat(Stream.of(process), process.descendants()))
        .filter(ProcessHandle::isAlive)
        .collect(Collectors.toSet());
  }
}
