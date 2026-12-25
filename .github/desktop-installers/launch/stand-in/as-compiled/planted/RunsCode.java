package planted;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class RunsCode {
  static {
    try {
      Files.createFile(Path.of(System.getenv("CODE_THAT_RAN")));
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  private RunsCode() {}
}
