import java.io.File;
import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

public final class EveryClass {
  private static final String CLASS_SUFFIX = ".class";

  private final Set<String> classes;
  private final Set<String> packages;

  private EveryClass(Set<String> classes) {
    this.classes = classes;
    this.packages = classes.stream().map(EveryClass::packageOf).collect(Collectors.toSet());
  }

  public static void premain(String report) {
    try {
      publish(new EveryClass(classesOfTheApp()).findings(), Path.of(report));
    } catch (Throwable failure) {
      failure.printStackTrace();
    } finally {
      Runtime.getRuntime().halt(0);
    }
  }

  private static void publish(List<String> findings, Path report) throws IOException {
    String lines = findings.stream().map(finding -> finding + "\n").collect(Collectors.joining());
    Path unfinished = Files.writeString(report.resolveSibling("unfinished"), lines);
    Files.move(unfinished, report, StandardCopyOption.ATOMIC_MOVE);
  }

  private static Set<String> classesOfTheApp() throws IOException, URISyntaxException {
    Path thisCheck = Path.of(EveryClass.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    Set<String> classes = new TreeSet<>();
    for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
      Path jar = Path.of(entry);
      if (Files.isRegularFile(jar) && !Files.isSameFile(jar, thisCheck)) classes.addAll(classesIn(jar));
    }
    if (classes.isEmpty()) throw new IllegalStateException("no class in the jars of the app's class path");
    return classes;
  }

  private static Set<String> classesIn(Path jar) throws IOException {
    try (JarFile archive = new JarFile(jar.toFile(), false, ZipFile.OPEN_READ, Runtime.version());
        Stream<String> names = archive.versionedStream().map(entry -> entry.getName())) {
      return names
          .filter(name -> name.endsWith(CLASS_SUFFIX) && !name.startsWith("META-INF/"))
          .filter(name -> !name.equals("module-info.class"))
          .map(name -> name.substring(0, name.length() - CLASS_SUFFIX.length()).replace('/', '.'))
          .collect(Collectors.toSet());
    }
  }

  private static String packageOf(String className) {
    return className.substring(0, Math.max(0, className.lastIndexOf('.')));
  }

  private List<String> findings() {
    return classes.stream().flatMap(name -> finding(name).stream()).toList();
  }

  private Optional<String> finding(String className) {
    try {
      Class<?> type = Class.forName(className, false, ClassLoader.getSystemClassLoader());
      if (!isFromTheRuntime(type)) linkWithoutInitializing(type);
      return Optional.empty();
    } catch (LinkageError | ClassNotFoundException | SecurityException error) {
      return Optional.of(missingClass(error)
          .filter(missing -> !packages.contains(packageOf(missing)))
          .map(missing -> "unchecked the app's class " + className + " is not checked: it needs " + missing
              + ", whose library the app does not ship")
          .orElseGet(() -> "refused the app's class " + className + " does not load: " + firstLineOf(error)));
    }
  }

  private static boolean isFromTheRuntime(Class<?> type) {
    return type.getModule().isNamed();
  }

  private static void linkWithoutInitializing(Class<?> type) {
    try {
      MethodHandles.privateLookupIn(type, MethodHandles.lookup())
          .findVirtual(type, "hashCode", MethodType.methodType(int.class));
    } catch (ReflectiveOperationException failure) {
      if (failure.getCause() instanceof LinkageError refusal) throw refusal;
      throw new IllegalStateException("could not link " + type.getName(), failure);
    }
  }

  private static Optional<String> missingClass(Throwable error) {
    return error instanceof NoClassDefFoundError && error.getCause() instanceof ClassNotFoundException missing
        ? Optional.of(missing.getMessage())
        : Optional.empty();
  }

  private static String firstLineOf(Throwable error) {
    return error.toString().lines().findFirst().orElseThrow();
  }
}
