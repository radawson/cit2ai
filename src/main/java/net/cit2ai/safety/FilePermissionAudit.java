package net.cit2ai.safety;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Warns when personality files can be rewritten by other local users.
 */
public final class FilePermissionAudit {
    private FilePermissionAudit() {
    }

    public static List<String> inspect(Path folder) {
        List<String> warnings = new ArrayList<>();
        if (folder == null || !Files.exists(folder)) {
            return warnings;
        }
        if (!FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            return warnings;
        }
        inspectPath(folder, warnings);
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
            for (Path path : stream) {
                if (Files.isRegularFile(path)) {
                    inspectPath(path, warnings);
                }
            }
        } catch (IOException ex) {
            warnings.add("Unable to inspect personality file permissions: " + ex.getMessage());
        }
        return warnings;
    }

    public static void warn(Path folder, Logger logger) {
        if (logger == null) {
            return;
        }
        for (String warning : inspect(folder)) {
            logger.warning(warning);
        }
    }

    private static void inspectPath(Path path, List<String> warnings) {
        try {
            PosixFileAttributeView view = Files.getFileAttributeView(path, PosixFileAttributeView.class);
            if (view == null) {
                return;
            }
            PosixFileAttributes attrs = view.readAttributes();
            Set<PosixFilePermission> perms = attrs.permissions();
            if (perms.contains(PosixFilePermission.OTHERS_WRITE) || perms.contains(PosixFilePermission.GROUP_WRITE)) {
                warnings.add("Personality path is writable by group or others: " + path
                        + " permissions=" + PosixFilePermissions.toString(perms));
            }
            UserPrincipal owner = attrs.owner();
            String serverUser = System.getProperty("user.name", "");
            if (owner != null && !serverUser.isBlank() && !owner.getName().equals(serverUser)
                    && !owner.getName().endsWith("\\" + serverUser)) {
                warnings.add("Personality path is not owned by the server user '" + serverUser + "': "
                        + path + " owner=" + owner.getName());
            }
        } catch (IOException | UnsupportedOperationException ex) {
            warnings.add("Unable to read permissions for " + path + ": " + ex.getMessage());
        }
    }
}
