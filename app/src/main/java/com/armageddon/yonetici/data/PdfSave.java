package com.armageddon.yonetici.data;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

/**
 * One output transaction on a local filesystem. A hidden staging file/directory is created
 * next to the requested destination, so there is no second final copy. The original is
 * replaced only after a complete staged file and a successful same-filesystem atomic move.
 */
public final class PdfSave implements AutoCloseable {
    public static final class ChangedDestinationException extends IOException {
        public ChangedDestinationException() { super("PDF destination changed while saving"); }
    }

    private static final LinkOption NO_LINK = LinkOption.NOFOLLOW_LINKS;

    private final Path target;
    private final Path stage;
    private final boolean folder;
    private final Stamp expected;
    private boolean committed;

    private PdfSave(Path target, Path stage, boolean folder, Stamp expected) {
        this.target = target;
        this.stage = stage;
        this.folder = folder;
        this.expected = expected;
    }

    /** A user-provided name is a leaf, never an absolute path or a traversal. */
    public static File destination(File parent, String proposed, boolean folder) {
        String name = proposed.trim();
        if (!validName(name)) throw new IllegalArgumentException("Invalid PDF output name");
        if (!folder && !name.toLowerCase(Locale.ROOT).endsWith(".pdf")) name += ".pdf";
        if (!validName(name)) throw new IllegalArgumentException("Invalid PDF output name");
        return new File(parent, name);
    }

    public static boolean validName(String name) {
        if (name == null || name.isEmpty() || name.equals(".") || name.equals("..") ||
            name.startsWith(".armageddon-pdf-") || name.getBytes(StandardCharsets.UTF_8).length > 230) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '/' || c == '\\' || Character.isISOControl(c)) return false;
        }
        return true;
    }

    /**
     * replace is only set by the UI after an explicit Save action/overwrite confirmation.
     * Existing directories never qualify for replacement. Filesystems without atomic
     * replacement can only Save As; no delete-and-copy fallback is performed.
     */
    public static PdfSave begin(File destination, boolean replace, boolean folder, Runnable canceled)
            throws IOException {
        Objects.requireNonNull(canceled);
        if (!validName(destination.getName()) || (replace && folder)) throw new IllegalArgumentException("Invalid PDF destination");
        File rawParent = destination.getAbsoluteFile().getParentFile();
        if (rawParent == null) throw new AccessDeniedException(destination.toString());
        File parent = rawParent.getCanonicalFile();
        if (!parent.isDirectory() || !parent.canWrite()) throw new AccessDeniedException(parent.toString());
        Path path = new File(parent, destination.getName()).toPath();
        canceled.run();
        Stamp expected = null;
        if (replace) {
            if (!Files.isRegularFile(path, NO_LINK) || !Files.isWritable(path))
                throw new AccessDeniedException(path.toString());
            expected = stamp(path, canceled);
        } else if (Files.exists(path, NO_LINK)) {
            throw new FileAlreadyExistsException(path.toString());
        }
        Path staged = folder
                ? Files.createTempDirectory(parent.toPath(), ".armageddon-pdf-")
                : Files.createTempFile(parent.toPath(), ".armageddon-pdf-", ".part");
        return new PdfSave(path, staged, folder, expected);
    }

    public File staging() { return stage.toFile(); }

    public File commit(Runnable canceled) throws IOException {
        if (committed) throw new IllegalStateException("PDF output already saved");
        canceled.run();
        if (folder) {
            if (!Files.isDirectory(stage, NO_LINK)) throw new IOException("Missing PDF output");
            File[] files = stage.toFile().listFiles();
            if (files == null || files.length == 0) throw new IOException("Empty PDF output");
            for (File file : files) {
                canceled.run();
                verifyOutput(file.toPath());
            }
        } else verifyOutput(stage);
        if (expected != null) {
            if (!Files.isRegularFile(target, NO_LINK) || !expected.same(stamp(target, canceled)))
                throw new ChangedDestinationException();
            canceled.run();
            // ATOMIC_MOVE is a requirement, not a hint: failure leaves the staged output
            // private and the old document in place. No remove-then-rename fallback.
            Files.move(stage, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } else {
            canceled.run();
            if (Files.exists(target, NO_LINK)) throw new FileAlreadyExistsException(target.toString());
            // Standard no-replace move; source and target are on the same parent filesystem.
            Files.move(stage, target);
        }
        committed = true;
        return target.toFile();
    }

    private static void verifyOutput(Path output) throws IOException {
        if (!Files.isRegularFile(output, NO_LINK) || Files.size(output) <= 0)
            throw new IOException("Missing or empty PDF output");
        // Flush written bytes before replacement. A failure stops before changing the target.
        try (FileChannel channel = FileChannel.open(output, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            channel.force(true);
        }
    }

    private static final class Stamp {
        final BasicFileAttributes attributes;
        final byte[] digest;
        Stamp(BasicFileAttributes attributes, byte[] digest) { this.attributes = attributes; this.digest = digest; }
        boolean same(Stamp other) {
            return sameAttrs(attributes, other.attributes) && Arrays.equals(digest, other.digest);
        }
    }

    private static boolean sameAttrs(BasicFileAttributes left, BasicFileAttributes right) {
        return left.isRegularFile() && right.isRegularFile() && left.size() == right.size()
                && left.lastModifiedTime().equals(right.lastModifiedTime())
                && (left.fileKey() == null || right.fileKey() == null || Objects.equals(left.fileKey(), right.fileKey()));
    }

    private static Stamp stamp(Path path, Runnable canceled) throws IOException {
        BasicFileAttributes before = Files.readAttributes(path, BasicFileAttributes.class, NO_LINK);
        if (!before.isRegularFile()) throw new ChangedDestinationException();
        final MessageDigest hash;
        try { hash = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
        byte[] buffer = new byte[65536];
        try (InputStream input = Files.newInputStream(path, NO_LINK)) {
            for (int n; (n = input.read(buffer)) != -1;) {
                canceled.run();
                if (n > 0) hash.update(buffer, 0, n);
            }
        }
        BasicFileAttributes after = Files.readAttributes(path, BasicFileAttributes.class, NO_LINK);
        if (!sameAttrs(before, after)) throw new ChangedDestinationException();
        return new Stamp(after, hash.digest());
    }

    @Override public void close() throws IOException {
        if (!committed && Files.exists(stage, NO_LINK)) {
            // Do not follow symlinks in the temporary directory when cleaning up.
            Files.walkFileTree(stage, new SimpleFileVisitor<Path>() {
                @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.deleteIfExists(file);
                    return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult postVisitDirectory(Path directory, IOException error) throws IOException {
                    if (error != null) throw error;
                    Files.deleteIfExists(directory);
                    return FileVisitResult.CONTINUE;
                }
            });
        }
    }
}
