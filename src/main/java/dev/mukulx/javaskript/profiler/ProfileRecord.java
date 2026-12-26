package dev.mukulx.javaskript.profiler;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongFieldUpdater;
import java.util.concurrent.atomic.LongAdder;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * Thread-safe statistical record for profiling execution times of script events, tasks, and
 * commands.
 */
public class ProfileRecord {

  private final String category; // EVENT, TASK, COMMAND
  private final String identifier; // e.g. "PlayerMoveEvent", "runTimer#1", "/heal"
  // The session this record belongs to; meters look the next one up when it is over
  final ScriptProfiler.Session session;
  // In the object itself, unlike an AtomicLong: it changes on every call of a handler
  private volatile long count;
  private static final AtomicLongFieldUpdater<ProfileRecord> COUNT =
      AtomicLongFieldUpdater.newUpdater(ProfileRecord.class, "count");
  private final LongAdder totalNanos = new LongAdder();
  private final AtomicLong maxNanos = new AtomicLong(0);
  private final AtomicLong minNanos = new AtomicLong(Long.MAX_VALUE);
  private final AtomicLong recentNanos = new AtomicLong(0);

  public ProfileRecord(String category, String identifier) {
    this(category, identifier, null);
  }

  ProfileRecord(String category, String identifier, ScriptProfiler.Session session) {
    this.session = session;
    this.category = category;
    this.identifier = identifier;
  }

  /**
   * Record an execution sample.
   *
   * @param durationNanos Duration in nanoseconds
   */
  public void record(long durationNanos) {
    countCall();
    recordTime(durationNanos, 1);
  }

  /** Count a call without its duration, and return how many there are now. */
  long countCall() {
    return COUNT.incrementAndGet(this);
  }

  /**
   * Add the duration of a call that was already counted.
   *
   * @param calls how many calls it stands for, itself included
   */
  void recordTime(long durationNanos, int calls) {
    totalNanos.add(durationNanos * calls);
    recentNanos.set(durationNanos);
    // Read first: new extremes are rare, and a plain read does not contend between threads
    if (durationNanos > maxNanos.get()) {
      maxNanos.accumulateAndGet(durationNanos, Math::max);
    }
    if (durationNanos < minNanos.get()) {
      minNanos.accumulateAndGet(durationNanos, Math::min);
    }
  }

  public String getCategory() {
    return category;
  }

  public String getIdentifier() {
    return identifier;
  }

  public long getCount() {
    return count;
  }

  public long getTotalNanos() {
    return totalNanos.sum();
  }

  public double getTotalMillis() {
    return totalNanos.sum() / 1_000_000.0;
  }

  public double getAverageMicros() {
    long c = count;
    if (c == 0) return 0.0;
    return (totalNanos.sum() / (double) c) / 1_000.0;
  }

  public double getAverageMillis() {
    long c = count;
    if (c == 0) return 0.0;
    return (totalNanos.sum() / (double) c) / 1_000_000.0;
  }

  public double getMaxMillis() {
    long max = maxNanos.get();
    return max / 1_000_000.0;
  }

  public double getMinMillis() {
    long min = minNanos.get();
    if (min == Long.MAX_VALUE) return 0.0;
    return min / 1_000_000.0;
  }

  public double getRecentMillis() {
    return recentNanos.get() / 1_000_000.0;
  }

  /**
   * Performance rating color indicator: 🟢 Green: < 0.05 ms (optimal) 🟡 Yellow: 0.05ms - 0.50ms
   * (moderate) 🟠 Gold: 0.50ms - 2.00ms (heavy) 🔴 Red: > 2.00ms (lag spike / slow)
   */
  public NamedTextColor getStatusColor() {
    double avg = getAverageMillis();
    if (avg < 0.05) return NamedTextColor.GREEN;
    if (avg < 0.50) return NamedTextColor.YELLOW;
    if (avg < 2.00) return NamedTextColor.GOLD;
    return NamedTextColor.RED;
  }

  public String getFormattedAverage() {
    double avgMicros = getAverageMicros();
    if (avgMicros < 1000.0) {
      return String.format("%.2f µs", avgMicros);
    }
    return String.format("%.3f ms", getAverageMillis());
  }

  public String getFormattedTotal() {
    double totalMs = getTotalMillis();
    if (totalMs < 1000.0) {
      return String.format("%.2f ms", totalMs);
    }
    return String.format("%.2f s", totalMs / 1000.0);
  }

  public String getFormattedMax() {
    double maxMs = getMaxMillis();
    if (maxMs < 1.0) {
      return String.format("%.2f µs", maxMs * 1000.0);
    }
    return String.format("%.2f ms", maxMs);
  }

  public void reset() {
    count = 0;
    totalNanos.reset();
    maxNanos.set(0);
    minNanos.set(Long.MAX_VALUE);
    recentNanos.set(0);
  }
}
