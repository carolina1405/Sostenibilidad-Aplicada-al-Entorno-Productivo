package parser;

import java.io.IOException;

public class CsvFileException extends IOException {
    public CsvFileException(String message, IOException cause) {
        super(message, cause);
    }
}
