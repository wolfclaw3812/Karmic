package karmic.data;

import java.io.IOException;

public final class DataLoadException extends IOException {
    public DataLoadException(String message) {
        super(message);
    }

    public DataLoadException(String message, Throwable cause) {
        super(message, cause);
    }
}
