package com.armageddon.yonetici;

import com.armageddon.yonetici.data.PdfSave;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.concurrent.CancellationException;
import org.junit.Test;
import static org.junit.Assert.*;

public class PdfSaveTest {
    private static final Runnable OK = () -> {};
    private static void bytes(File f, String value) throws Exception {
        Files.write(f.toPath(), value.getBytes(StandardCharsets.UTF_8));
    }
    private static String read(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }
    private static void names(File root, String... expected) {
        String[] actual = root.list();
        assertNotNull(actual);
        Arrays.sort(actual);
        Arrays.sort(expected);
        assertArrayEquals(expected, actual);
    }
    private static void clean(File file) throws Exception {
        if (file.isDirectory() && !Files.isSymbolicLink(file.toPath())) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) clean(child);
        }
        Files.deleteIfExists(file.toPath());
    }

    @Test public void saveAsProducesSingleFileAndRepeatedSaveReplacesOnlyWorkingCopy() throws Exception {
        File root = Files.createTempDirectory("pdf-save-test").toFile();
        try {
            File original = new File(root, "original.pdf");
            bytes(original, "original");
            File output = PdfSave.destination(root, "edited", false);
            try (PdfSave tx = PdfSave.begin(output, false, false, OK)) {
                bytes(tx.staging(), "first edit");
                assertFalse(output.exists());
                assertEquals("original", read(original));
                assertEquals(output, tx.commit(OK));
            }
            names(root, "original.pdf", "edited.pdf");
            try (PdfSave tx = PdfSave.begin(output, true, false, OK)) {
                bytes(tx.staging(), "second edit");
                assertEquals("first edit", read(output));
                tx.commit(OK);
            }
            assertEquals("second edit", read(output));
            assertEquals("original", read(original));
            names(root, "original.pdf", "edited.pdf");
        } finally { clean(root); }
    }

    @Test public void explicitOverwriteIsAtomicAndFailureRollsBack() throws Exception {
        File root = Files.createTempDirectory("pdf-replace-test").toFile();
        try {
            File original = new File(root, "original.pdf");
            bytes(original, "before");
            try {
                try (PdfSave tx = PdfSave.begin(original, true, false, OK)) {
                    bytes(tx.staging(), "partial");
                    throw new IllegalStateException("injected rendering failure");
                }
            } catch (IllegalStateException expected) {
                assertEquals("injected rendering failure", expected.getMessage());
            }
            assertEquals("before", read(original));
            names(root, "original.pdf");
            try (PdfSave tx = PdfSave.begin(original, true, false, OK)) {
                bytes(tx.staging(), "complete");
                assertEquals("before", read(original));
                tx.commit(OK);
            }
            assertEquals("complete", read(original));
            names(root, "original.pdf");
        } finally { clean(root); }
    }

    @Test public void changedTargetAndLateConflictCannotOverwriteOtherFiles() throws Exception {
        File root = Files.createTempDirectory("pdf-conflict-test").toFile();
        try {
            File source = new File(root, "source.pdf");
            bytes(source, "old");
            FileTime stamp = Files.getLastModifiedTime(source.toPath());
            try (PdfSave tx = PdfSave.begin(source, true, false, OK)) {
                bytes(tx.staging(), "our pending edit");
                // Even same size, same timestamp must not bypass content guard.
                bytes(source, "new");
                Files.setLastModifiedTime(source.toPath(), stamp);
                assertThrows(PdfSave.ChangedDestinationException.class, () -> tx.commit(OK));
            }
            assertEquals("new", read(source));
            assertThrows(FileAlreadyExistsException.class, () -> PdfSave.begin(source, false, false, OK));
            File output = new File(root, "output.pdf");
            try (PdfSave tx = PdfSave.begin(output, false, false, OK)) {
                bytes(tx.staging(), "our output");
                bytes(output, "someone else's output");
                assertThrows(FileAlreadyExistsException.class, () -> tx.commit(OK));
            }
            assertEquals("someone else's output", read(output));
            names(root, "source.pdf", "output.pdf");
        } finally { clean(root); }
    }

    @Test public void cancelAndEmptyOutputNeverReplaceOriginal() throws Exception {
        File root = Files.createTempDirectory("pdf-cancel-test").toFile();
        try {
            File source = new File(root, "source.pdf");
            bytes(source, "original");
            try (PdfSave tx = PdfSave.begin(source, true, false, OK)) {
                bytes(tx.staging(), "finished but canceled");
                assertThrows(CancellationException.class, () -> tx.commit(() -> { throw new CancellationException(); }));
            }
            try (PdfSave tx = PdfSave.begin(source, true, false, OK)) {
                assertThrows(java.io.IOException.class, () -> tx.commit(OK));
            }
            assertEquals("original", read(source));
            names(root, "source.pdf");
        } finally { clean(root); }
    }

    @Test public void multiOutputOnlyCreatesIntentionalFolderAndCannotReplaceFolder() throws Exception {
        File root = Files.createTempDirectory("pdf-split-test").toFile();
        try {
            File folder = PdfSave.destination(root, "pages", true);
            try (PdfSave tx = PdfSave.begin(folder, false, true, OK)) {
                bytes(new File(tx.staging(), "page-1.jpg"), "one");
                bytes(new File(tx.staging(), "page-2.jpg"), "two");
                tx.commit(OK);
            }
            names(root, "pages");
            names(folder, "page-1.jpg", "page-2.jpg");
            assertThrows(IllegalArgumentException.class, () -> PdfSave.begin(folder, true, true, OK));
            assertThrows(FileAlreadyExistsException.class, () -> PdfSave.begin(folder, false, true, OK));
        } finally { clean(root); }
    }

    @Test public void traversalAndSymbolicLinkDestinationAreNotWritableTargets() throws Exception {
        File root = Files.createTempDirectory("pdf-path-test").toFile();
        try {
            assertThrows(IllegalArgumentException.class, () -> PdfSave.destination(root, "../escape", false));
            assertThrows(IllegalArgumentException.class, () -> PdfSave.destination(root, "a\\b", false));
            File source = new File(root, "source.pdf");
            bytes(source, "keep");
            Path link = new File(root, "link.pdf").toPath();
            Files.createSymbolicLink(link, source.toPath());
            assertThrows(java.io.IOException.class, () -> PdfSave.begin(link.toFile(), true, false, OK));
            assertThrows(FileAlreadyExistsException.class, () -> PdfSave.begin(link.toFile(), false, false, OK));
            assertEquals("keep", read(source));
            names(root, "source.pdf", "link.pdf");
        } finally { clean(root); }
    }
}
