package android.os;

public class Device implements Stoppable {
    public int get(int index) { return index; }
    public void set(int index, int value) {}
    public int plus(int n) { return n; }
    public int unaryMinus() { return 0; }
    public static final String MODE = "modern";
    public int state;
    public Device() {}
    public Device(String name) {}
    public void start() {}
    public void start(int mode) {}
    public void start(String mode) {}
    public void stop() {}
    public int getLevel() { return 0; }
    public void setLevel(int level) {}
}
