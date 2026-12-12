package karmic.run;

/**
 * Effect executed immediately after a Realm Breakthrough's state updates
 * (Realm increment, HP update, and slot capacity updates) have completed.
 */
@FunctionalInterface
public interface BreakthroughEffect {
    void onBreakthrough(RunSession session, int previousRealm, int newRealm);
}
