package client;

import java.io.IOException;

public class EsiosApiException extends IOException {
    public EsiosApiException(String message) {
        super(message);
    }

    public EsiosApiException(String message, Throwable cause) {
        super(message, cause);
    }
}
