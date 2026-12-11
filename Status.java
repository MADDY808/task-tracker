/**
 * The three states a task can be in.
 * The "label" is the exact text stored in tasks.json and typed on the command line.
 */
public enum Status {
    TODO("todo"),
    IN_PROGRESS("in-progress"),
    DONE("done");

    private final String label;

    Status(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Converts text like "in-progress" back into Status.IN_PROGRESS. */
    public static Status fromLabel(String text) {
        for (Status s : values()) {
            if (s.label.equalsIgnoreCase(text)) {
                return s;
            }
        }
        throw new TaskException("Unknown status '" + text + "'. Use: todo, in-progress or done.");
    }
}
