package local.portkit.service;

import java.util.DoubleSummaryStatistics;
import java.util.List;

public record ServiceUsage(int samples, long observedMs, long runningMs, int starts, Long lastRunning,
                           Double averageCpu, Double peakCpu, Double averageMemory, Double peakMemory,
                           Double peakDisk) {
    static ServiceUsage summarize(List<ResourceMonitor.Point> points) {
        var totals = new Totals();
        for (var point : points) totals.add(point, true);
        return totals.result();
    }

    static final class Totals {
        private long observed, running;
        private int samples, starts;
        private Long lastRunning;
        private final DoubleSummaryStatistics cpu = new DoubleSummaryStatistics();
        private final DoubleSummaryStatistics memory = new DoubleSummaryStatistics();
        private final DoubleSummaryStatistics disk = new DoubleSummaryStatistics();
        private ResourceMonitor.Point previous;

        void add(ResourceMonitor.Point point, boolean continuous) {
            samples++;
            if (continuous && previous != null) {
                long interval = point.time() - previous.time();
                if (interval > 0 && interval <= 20_000) {
                    observed += interval;
                    if (previous.running()) running += interval;
                    else if (point.running()) starts++;
                }
            }
            if (point.running()) {
                lastRunning = point.time();
                if (point.cpu() != null) cpu.accept(point.cpu());
                if (point.memory() != null) memory.accept(point.memory());
            }
            if (point.disk() != null) disk.accept(point.disk());
            previous = point;
        }

        ServiceUsage result() {
            return new ServiceUsage(samples, observed, running, starts, lastRunning,
                cpu.getCount() == 0 ? null : cpu.getAverage(), cpu.getCount() == 0 ? null : cpu.getMax(),
                memory.getCount() == 0 ? null : memory.getAverage(), memory.getCount() == 0 ? null : memory.getMax(),
                disk.getCount() == 0 ? null : disk.getMax());
        }
    }
}
