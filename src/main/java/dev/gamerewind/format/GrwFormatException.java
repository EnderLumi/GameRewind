package dev.gamerewind.format;

import java.io.IOException;

/** A {@code .grw} file is malformed, truncated or from an unsupported version. */
public class GrwFormatException extends IOException {
    private static final long serialVersionUID = 1L;

    public GrwFormatException(String message) {
        super(message);
    }
}
