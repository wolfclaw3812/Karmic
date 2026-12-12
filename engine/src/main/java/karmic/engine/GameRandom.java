package karmic.engine;

import java.util.Random;

public final class GameRandom {
    private final long seed;
    private final Random random;

    public GameRandom(long seed) {
        this.seed = seed;
        this.random = new Random(seed);
    }

    public long seed() {
        return seed;
    }

    public int nextInt(int origin, int bound) {
        return random.nextInt(origin, bound);
    }

    public int nextInt(int bound) {
        return random.nextInt(bound);
    }

    public long nextLong() {
        return random.nextLong();
    }

    public long nextLong(long bound) {
        return random.nextLong(bound);
    }

    public double nextDouble() {
        return random.nextDouble();
    }
}
