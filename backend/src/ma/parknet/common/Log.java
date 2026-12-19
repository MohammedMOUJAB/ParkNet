package ma.parknet.common;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/** Journal console horodaté, avec le nom du thread (utile pour démontrer le multithreading). */
public final class Log {
    private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("HH:mm:ss");
    private Log() {}

    public static void info(String msg) {
        System.out.printf("%s [%-18s] %s%n", LocalTime.now().format(F), Thread.currentThread().getName(), msg);
    }
}
