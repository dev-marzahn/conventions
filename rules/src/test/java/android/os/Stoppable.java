package android.os;

public interface Stoppable {
    void stop();
    default void pause() {}
}
