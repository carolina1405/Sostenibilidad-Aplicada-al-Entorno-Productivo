package parser;

public class CsvValidationException extends IllegalArgumentException {
    public CsvValidationException(String message) {
        super(message);
    }

    public CsvValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
