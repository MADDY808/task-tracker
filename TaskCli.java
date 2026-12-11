import java.io.IOException;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Entry point. Reads the command-line arguments (positional) and runs the matching action.
 *
 *   java TaskCli add "Buy groceries"
 *   java TaskCli update 1 "Buy groceries and cook dinner"
 *   java TaskCli delete 1
 *   java TaskCli mark-in-progress 1
 *   java TaskCli mark-done 1
 *   java TaskCli list
 *   java TaskCli list done | todo | in-progress | not-done
 *   java TaskCli serve [port]        (opens the web page)
 */
public class TaskCli {

    public static void main(String[] args) {
        TaskStore store = new TaskStore(Paths.get("tasks.json")); // in the current directory

        if (args.length == 0) {
            printHelp();
            System.exit(1);
        }

        try {
            run(args, store);
        } catch (TaskException e) {
            System.err.println("Error: " + e.getMessage());
            System.exit(1);
        } catch (IOException e) {
            System.err.println("Error: could not read or write " + store.getFile() + ": " + e.getMessage());
            System.exit(1);
        }
    }

    private static void run(String[] args, TaskStore store) throws IOException {
        String command = args[0].toLowerCase();

        switch (command) {
            case "add": {
                require(args, 2, "add \"task description\"");
                Task t = store.add(joinFrom(args, 1));
                System.out.println("Task added successfully (ID: " + t.getId() + ")");
                break;
            }
            case "update": {
                require(args, 3, "update <id> \"new description\"");
                Task t = store.update(parseId(args[1]), joinFrom(args, 2));
                System.out.println("Task " + t.getId() + " updated successfully");
                break;
            }
            case "delete": {
                require(args, 2, "delete <id>");
                Task t = store.delete(parseId(args[1]));
                System.out.println("Task " + t.getId() + " deleted successfully");
                break;
            }
            case "mark-in-progress":
                markStatus(args, store, Status.IN_PROGRESS);
                break;
            case "mark-done":
                markStatus(args, store, Status.DONE);
                break;
            case "mark-todo":
                markStatus(args, store, Status.TODO);
                break;
            case "list": {
                if (args.length > 2) {
                    throw new TaskException("Too many arguments. Usage: list [done|todo|in-progress|not-done]");
                }
                String filter = args.length == 2 ? args[1] : null;
                printTable(store.list(filter), filter);
                break;
            }
            case "serve": {
                if (args.length > 2) {
                    throw new TaskException("Too many arguments. Usage: serve [port]");
                }
                int port = args.length == 2 ? parsePort(args[1]) : 8081;
                TaskWebServer.start(store, port); // keeps running until you press Ctrl+C
                break;
            }
            case "help":
            case "--help":
            case "-h":
                printHelp();
                break;
            default:
                throw new TaskException("Unknown command '" + args[0] + "'. Run 'java TaskCli help' to see all commands.");
        }
    }

    private static void markStatus(String[] args, TaskStore store, Status status) throws IOException {
        require(args, 2, args[0] + " <id>");
        if (args.length > 2) {
            throw new TaskException("Too many arguments. Usage: " + args[0] + " <id>");
        }
        Task t = store.setStatus(parseId(args[1]), status);
        System.out.println("Task " + t.getId() + " marked as " + status.label());
    }

    // ---------------------------------------------------------------- argument helpers

    private static void require(String[] args, int count, String usage) {
        if (args.length < count) {
            throw new TaskException("Missing argument. Usage: java TaskCli " + usage);
        }
    }

    /** Lets the user forget quotes: add Buy milk  ==  add "Buy milk". */
    private static String joinFrom(String[] args, int start) {
        return String.join(" ", Arrays.copyOfRange(args, start, args.length));
    }

    private static int parseId(String text) {
        try {
            int id = Integer.parseInt(text.trim());
            if (id <= 0) throw new NumberFormatException();
            return id;
        } catch (NumberFormatException e) {
            throw new TaskException("Task ID must be a positive whole number, got '" + text + "'.");
        }
    }

    private static int parsePort(String text) {
        try {
            int port = Integer.parseInt(text.trim());
            if (port < 1 || port > 65535) throw new NumberFormatException();
            return port;
        } catch (NumberFormatException e) {
            throw new TaskException("Port must be a number between 1 and 65535, got '" + text + "'.");
        }
    }

    // ---------------------------------------------------------------- output

    private static void printTable(List<Task> tasks, String filter) {
        if (tasks.isEmpty()) {
            System.out.println(filter == null ? "No tasks yet. Add one with: java TaskCli add \"...\""
                                              : "No tasks with status '" + filter + "'.");
            return;
        }
        String row = "%-4s %-12s %-40s %s%n";
        System.out.printf(row, "ID", "STATUS", "DESCRIPTION", "UPDATED");
        System.out.println(String.join("", Collections.nCopies(80, "-")));
        for (Task t : tasks) {
            String desc = t.getDescription();
            if (desc.length() > 40) desc = desc.substring(0, 37) + "...";
            System.out.printf(row, t.getId(), t.getStatus().label(), desc, t.getUpdatedAt());
        }
        System.out.println(tasks.size() + " task(s)");
    }

    private static void printHelp() {
        System.out.println(String.join("\n",
            "Task Tracker - usage: java TaskCli <command> [arguments]",
            "",
            "  add \"description\"            Add a new task",
            "  update <id> \"description\"    Change a task's description",
            "  delete <id>                  Delete a task",
            "  mark-in-progress <id>        Mark a task as in progress",
            "  mark-done <id>               Mark a task as done",
            "  mark-todo <id>               Move a task back to todo",
            "  list                         List all tasks",
            "  list done                    List tasks that are done",
            "  list todo                    List tasks not started yet",
            "  list in-progress             List tasks in progress",
            "  list not-done                List todo + in-progress tasks",
            "  serve [port]                 Open the web page (default port 8081)",
            "",
            "Tasks are stored in tasks.json in the current folder."));
    }
}
