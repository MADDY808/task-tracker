import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * One task. Each task has:
 *   id          - unique whole number (1, 2, 3 ...)
 *   description - what needs to be done
 *   status      - todo / in-progress / done
 *   createdAt   - when it was added
 *   updatedAt   - when it was last changed
 */
public class Task {
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final int id;
    private String description;
    private Status status;
    private final String createdAt;
    private String updatedAt;

    /** Creates a brand-new task (status starts as "todo"). */
    public Task(int id, String description) {
        this(id, description, Status.TODO, now(), null);
        this.updatedAt = this.createdAt;
    }

    /** Re-creates a task that was loaded from the JSON file. */
    public Task(int id, String description, Status status, String createdAt, String updatedAt) {
        this.id = id;
        this.description = description;
        this.status = status;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public static String now() {
        return LocalDateTime.now().format(TIME_FORMAT);
    }

    public int getId()             { return id; }
    public String getDescription() { return description; }
    public Status getStatus()      { return status; }
    public String getCreatedAt()   { return createdAt; }
    public String getUpdatedAt()   { return updatedAt; }

    public void setDescription(String description) {
        this.description = description;
        this.updatedAt = now();
    }

    public void setStatus(Status status) {
        this.status = status;
        this.updatedAt = now();
    }

    /** Turns this task into a JSON object, e.g. {"id": 1, "description": "Buy milk", ...} */
    public String toJson() {
        return "{\"id\": " + id
                + ", \"description\": " + Json.quote(description)
                + ", \"status\": " + Json.quote(status.label())
                + ", \"createdAt\": " + Json.quote(createdAt)
                + ", \"updatedAt\": " + Json.quote(updatedAt) + "}";
    }

    /** Builds a Task from one JSON object read out of tasks.json, checking every field. */
    public static Task fromMap(Map<String, Object> map) {
        Object id = map.get("id");
        Object description = map.get("description");
        Object status = map.get("status");
        if (!(id instanceof Long) || (Long) id <= 0 || (Long) id > Integer.MAX_VALUE) {
            throw new TaskException("tasks.json has a task with a missing or invalid \"id\".", 500);
        }
        if (!(description instanceof String)) {
            throw new TaskException("Task " + id + " in tasks.json has no \"description\".", 500);
        }
        if (!(status instanceof String)) {
            throw new TaskException("Task " + id + " in tasks.json has no \"status\".", 500);
        }
        String createdAt = map.get("createdAt") instanceof String ? (String) map.get("createdAt") : now();
        String updatedAt = map.get("updatedAt") instanceof String ? (String) map.get("updatedAt") : createdAt;
        try {
            return new Task(((Long) id).intValue(), (String) description,
                    Status.fromLabel((String) status), createdAt, updatedAt);
        } catch (TaskException e) {
            throw new TaskException("Task " + id + " in tasks.json has invalid status: " + e.getMessage(), 500);
        }
    }
}
