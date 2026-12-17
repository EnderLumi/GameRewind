package dev.gamerewind.format;

/** Creates codec instances by id (one instance per thread). */
public final class Codecs {
    private Codecs() {}

    /**
     * Default level for recording (setting "Kompressionsstufe"). Measured on a real server recording: level 3
     * is 4.5 % smaller than level 1 at the same CPU time (see ARCHITECTURE.md, Measurements).
     */
    public static final int DEFAULT_DEFLATE_LEVEL = 3;

    public static Codec create(int id) throws GrwFormatException {
        return switch (id) {
            case StoreCodec.ID -> new StoreCodec();
            // the level only matters for compression; any level can decompress
            case DeflateCodec.ID -> new DeflateCodec(DEFAULT_DEFLATE_LEVEL);
            default -> throw new GrwFormatException("Unknown codec id " + id);
        };
    }
}
