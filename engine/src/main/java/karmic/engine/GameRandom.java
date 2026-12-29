package karmic.engine;

public final class GameRandom {
    private final long seed;
    private long state;

    public GameRandom(long seed) {
        this(seed, seed);
    }

    private GameRandom(long seed, long state) {
        this.seed = seed;
        this.state = state;
    }

    public static GameRandom fromState(long seed, long state) {
        return new GameRandom(seed, state);
    }

    public long seed() {
        return seed;
    }

    public long state() {
        return state;
    }

    public GameRandom copy() {
        return new GameRandom(seed, state);
    }

    public int nextInt(int origin, int bound) {
        if (origin >= bound) {
            throw new IllegalArgumentException("bound must be greater than origin");
        }
        long span = (long) bound - (long) origin;
        return (int) (origin + nextLong(span));
    }

    public int nextInt(int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("bound must be positive");
        }
        return (int) nextLong((long) bound);
    }

    public long nextLong() {
        long z = (state += 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    public long nextLong(long bound) {
        if (bound <= 0L) {
            throw new IllegalArgumentException("bound must be positive");
        }
        long m = bound - 1L;
        long r = nextLong() >>> 1;
        if ((bound & m) == 0L) {
            return r & m;
        }
        for (long u = r; (u - (r = u % bound)) + m < 0L; u = nextLong() >>> 1) {
            // Reject values in the trailing incomplete bucket to keep sampling uniform.
        }
        return r;
    }

    public double nextDouble() {
        return (nextLong() >>> 11) * 0x1.0p-53;
    }
}
