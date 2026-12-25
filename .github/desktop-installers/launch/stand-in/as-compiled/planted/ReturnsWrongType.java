package planted;

public final class ReturnsWrongType {
  private ReturnsWrongType() {}

  public static Paper paperOf(Sheet sheet) {
    return sheet;
  }
}
