package net.cit2ai.storage;

final class JdbcDrivers {
    private JdbcDrivers() {
    }

    static String sqlite() {
        return firstPresent("net.cit2ai.libs.sqlite.JDBC", "org.sqlite.JDBC");
    }

    static String mysql() {
        return firstPresent("net.cit2ai.libs.mysql.cj.jdbc.Driver", "com.mysql.cj.jdbc.Driver");
    }

    private static String firstPresent(String relocated, String original) {
        try {
            Class.forName(relocated);
            return relocated;
        } catch (ClassNotFoundException ignored) {
            try {
                Class.forName(original);
                return original;
            } catch (ClassNotFoundException ex) {
                throw new IllegalStateException("JDBC driver not found: " + original, ex);
            }
        }
    }
}
