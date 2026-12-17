package dev.gamerewind.format;

/** One segment as listed in the file index. Times are session microseconds. */
public record IndexEntry(long fileOffset, long startUs, long endUs, int flags, int segmentIndex) {
    public boolean hasKeyframe() {
        return (flags & GrwFormat.FLAG_KEYFRAME) != 0;
    }
}
