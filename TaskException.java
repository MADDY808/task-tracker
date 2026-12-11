/**
 * An error caused by the user's input or by the data file (not a bug).
 * The message is meant to be shown to the user as-is.
 * httpStatus is used by the web server: 400 = bad request, 404 = not found.
 */
public class TaskException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final int httpStatus;

    public TaskException(String message) {
        this(message, 400);
    }

    public TaskException(String message, int httpStatus) {
        super(message);
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
