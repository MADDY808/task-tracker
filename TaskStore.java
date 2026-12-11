import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Reads and writes tasks.json. All task operations go through this class,
 * so the command line and the web page always behave the same way.
 *
 * Every operation follows the same pattern:  load file -> change list -> save file.
 * Loading fresh each time means the CLI and the web page never get out of sync.
 */
public class TaskStore {
    private static final int MAX_DESCRIPTION_LENGTH = 500;

    private final Path file;

    public TaskStore(Path file) {
        this.file = file;
    }

    public Path getFile() {
        return file;
    }

    // ---------------------------------------------------------------- operations

    public synchronized Task add(String description) throws IOException {
        List<Task> tasks = load();
        Task task = new Task(nextId(tasks), cleanDescription(description));
        tasks.add(task);
        save(tasks);
        return task;
    }

    public synchronized Task update(int id, String description) throws IOException {
        return update(id, description, null);
    }

    public synchronized Task update(int id, String description, Status status) throws IOException {
        String cleanDesc = description != null ? cleanDescription(description) : null;
        List<Task> tasks = load();
        Task task = find(tasks, id);
        if (cleanDesc != null) {
            task.setDescription(cleanDesc);
        }
        if (status != null) {
            task.setStatus(status);
        }
        save(tasks);
        return task;
    }

    public synchronized Task delete(int id) throws IOException {
        List<Task> tasks = load();
        Task task = find(tasks, id);
        tasks.remove(task);
        save(tasks);
        return task;
    }

    public synchronized Task setStatus(int id, Status status) throws IOException {
        List<Task> tasks = load();
        Task task = find(tasks, id);
        task.setStatus(status);
        save(tasks);
        return task;
    }

    /**
     * filter = null        -> every task
     * filter = "done", "todo", "in-progress"
     * filter = "not-done"  -> todo + in-progress
     */
    public synchronized List<Task> list(String filter) throws IOException {
        List<Task> all = load();
        if (filter == null || filter.trim().isEmpty() || filter.equalsIgnoreCase("all")) {
            return all;
        }
        List<Task> result = new ArrayList<>();
        if (filter.equalsIgnoreCase("not-done")) {
            for (Task t : all) {
                if (t.getStatus() != Status.DONE) result.add(t);
            }
            return result;
        }
        Status wanted;
        try {
            wanted = Status.fromLabel(filter);
        } catch (TaskException e) {
            throw new TaskException("Unknown filter '" + filter + "'. Use: done, todo, in-progress or not-done.");
        }
        for (Task t : all) {
            if (t.getStatus() == wanted) result.add(t);
        }
        return result;
    }

    // ---------------------------------------------------------------- file handling

    /** Reads every task from the file. Creates an empty file if it does not exist yet. */
    public synchronized List<Task> load() throws IOException {
        if (!Files.exists(file)) {
            List<Task> empty = new ArrayList<>();
            save(empty);
            return empty;
        }
        String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim();
        if (text.isEmpty()) {
            return new ArrayList<>(); // an empty file just means "no tasks yet"
        }

        Object root;
        try {
            root = Json.parse(text);
        } catch (IllegalArgumentException e) {
            // We do NOT overwrite a broken file - that would destroy the user's data.
            throw new TaskException(file + " is corrupted (" + e.getMessage()
                    + "). Fix it by hand or rename it to start fresh.", 500);
        }
        if (!(root instanceof List)) {
            throw new TaskException(file + " must contain a JSON array [ ... ] of tasks.", 500);
        }

        List<Task> tasks = new ArrayList<>();
        for (Object item : (List<?>) root) {
            if (!(item instanceof Map)) {
                throw new TaskException(file + " contains something that is not a task object.", 500);
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) item;
            tasks.add(Task.fromMap(map));
        }
        return tasks;
    }

    /**
     * Writes all tasks to the file. We first write to a temporary file and then
     * rename it over the real one, so a crash halfway through never leaves a half-written file.
     */
    private void save(List<Task> tasks) throws IOException {
        StringBuilder sb = new StringBuilder("[\n");
        for (int i = 0; i < tasks.size(); i++) {
            sb.append("  ").append(tasks.get(i).toJson());
            sb.append(i < tasks.size() - 1 ? ",\n" : "\n");
        }
        sb.append("]\n");

        Path absolute = file.toAbsolutePath();
        Path parent = absolute.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temp = absolute.resolveSibling(absolute.getFileName() + ".tmp");
        Files.write(temp, sb.toString().getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(temp, absolute, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, absolute, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    // ---------------------------------------------------------------- helpers

    private static int nextId(List<Task> tasks) {
        int max = 0;
        for (Task t : tasks) {
            max = Math.max(max, t.getId());
        }
        return max + 1; // IDs are never reused while higher IDs exist
    }

    private static Task find(List<Task> tasks, int id) {
        for (Task t : tasks) {
            if (t.getId() == id) return t;
        }
        throw new TaskException("Task with ID " + id + " not found.", 404);
    }

    private static String cleanDescription(String description) {
        if (description == null || description.trim().isEmpty()) {
            throw new TaskException("Task description cannot be empty.");
        }
        String clean = description.trim();
        if (clean.length() > MAX_DESCRIPTION_LENGTH) {
            throw new TaskException("Task description is too long (max " + MAX_DESCRIPTION_LENGTH + " characters).");
        }
        return clean;
    }
}
