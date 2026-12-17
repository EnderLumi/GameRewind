package dev.gamerewind.record;

import dev.gamerewind.format.GrwFormat;

import java.util.ArrayList;
import java.util.List;

/**
 * RAM ring of sealed segments for the clip hotkey (spec 5.4). Only used on the recorder thread.
 *
 * <p>Trimming keeps exactly what a clip of {@code clipLengthUs} needs: the oldest segments are dropped as
 * long as a keyframe segment starting at or before {@code newestEnd - clipLength} remains, and always when
 * the memory limit is exceeded ("whatever is reached first wins", like OBS).
 */
public final class SegmentRing {
    private final ArrayList<SealedSegment> segments = new ArrayList<>();
    private long bytes;
    private long maxBytes;
    private long clipLengthUs;
    private long memoryTrims;

    public SegmentRing(long maxBytes, long clipLengthUs) {
        configure(maxBytes, clipLengthUs);
    }

    public void configure(long maxBytes, long clipLengthUs) {
        this.maxBytes = Math.max(1, maxBytes);
        this.clipLengthUs = Math.max(0, clipLengthUs);
        trim();
    }

    public void add(SealedSegment s) {
        segments.add(s);
        bytes += s.memoryBytes();
        trim();
    }

    public void clear() {
        segments.clear();
        bytes = 0;
    }

    private void trim() {
        while (segments.size() > 1 && bytes > maxBytes) {
            removeOldest();
            memoryTrims++;
        }
        if (segments.size() < 2) return;
        long threshold = segments.getLast().endUs - clipLengthUs;
        int keep = -1;
        for (int i = segments.size() - 1; i >= 1; i--) {
            SealedSegment s = segments.get(i);
            if (s.hasFlag(GrwFormat.FLAG_KEYFRAME) && s.startUs <= threshold) {
                keep = i;
                break;
            }
        }
        for (int i = 0; i < keep; i++) removeOldest();
    }

    private void removeOldest() {
        SealedSegment s = segments.removeFirst();
        bytes -= s.memoryBytes();
    }

    /** Result of selecting segments for a clip. */
    public record Selection(List<SealedSegment> segments, long requestedStartUs, boolean shortened) {
        public boolean isEmpty() {
            return segments.isEmpty();
        }

        /** Session time from which the clip should be shown (the part before only rebuilds the world). */
        public long viewStartUs() {
            if (segments.isEmpty()) return requestedStartUs;
            return Math.max(requestedStartUs, segments.getFirst().startUs);
        }
    }

    /**
     * Segments from the last keyframe at or before {@code clipStartUs} up to the newest one. If the buffer does
     * not reach back that far, starts at the oldest available keyframe ({@code shortened = true}).
     */
    public Selection selectFrom(long clipStartUs) {
        int start = -1;
        int firstKeyframe = -1;
        for (int i = 0; i < segments.size(); i++) {
            SealedSegment s = segments.get(i);
            if (!s.hasFlag(GrwFormat.FLAG_KEYFRAME)) continue;
            if (firstKeyframe < 0) firstKeyframe = i;
            if (s.startUs <= clipStartUs) start = i;
            else break;
        }
        boolean shortened = false;
        if (start < 0) {
            start = firstKeyframe;
            shortened = true;
        }
        if (start < 0) return new Selection(List.of(), clipStartUs, true);
        return new Selection(List.copyOf(segments.subList(start, segments.size())), clipStartUs, shortened);
    }

    /** Segments from the newest keyframe on (used when a recording starts mid-session). */
    public List<SealedSegment> fromLastKeyframe() {
        for (int i = segments.size() - 1; i >= 0; i--) {
            if (segments.get(i).hasFlag(GrwFormat.FLAG_KEYFRAME)) {
                return List.copyOf(segments.subList(i, segments.size()));
            }
        }
        return List.of();
    }

    public int size() {
        return segments.size();
    }

    public long bytes() {
        return bytes;
    }

    public long coveredUs() {
        return segments.isEmpty() ? 0 : segments.getLast().endUs - segments.getFirst().startUs;
    }

    /** How often the memory limit forced dropping segments. */
    public long memoryTrims() {
        return memoryTrims;
    }
}
