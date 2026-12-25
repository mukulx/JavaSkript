package dev.mukulx.javaskript.script;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * File system access for the scripts folder. Symbolic links are followed, and an unreadable entry
 * or a link loop is skipped instead of hiding every other script. Results are sorted, so the order
 * does not depend on the file system.
 */
final class ScriptFiles {

  private ScriptFiles() {}

  /** Every .java file below the folder. */
  static List<File> scripts(File root) {
    List<File> files = new ArrayList<>();
    walk(root.toPath(), files, null);
    files.sort(null);
    return files;
  }

  /** Every folder below the root, without the root itself. */
  static List<File> directories(File root) {
    List<File> directories = new ArrayList<>();
    walk(root.toPath(), null, directories);
    directories.sort(null);
    return directories;
  }

  private static void walk(Path root, List<File> scripts, List<File> directories) {
    if (!Files.isDirectory(root)) {
      return;
    }
    try {
      Files.walkFileTree(
          root,
          EnumSet.of(FileVisitOption.FOLLOW_LINKS),
          Integer.MAX_VALUE,
          new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) {
              if (directories != null && !dir.equals(root)) {
                directories.add(dir.toFile());
              }
              return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
              if (scripts != null
                  && attributes.isRegularFile()
                  && file.getFileName().toString().endsWith(".java")) {
                scripts.add(file.toFile());
              }
              return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException error) {
              return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException error) {
              return FileVisitResult.CONTINUE;
            }
          });
    } catch (IOException ignored) {
      // Every visitor method continues, so there is nothing left that could throw
    }
  }

  /**
   * Rename a file or folder, refusing to replace an existing one. {@link File#renameTo} silently
   * overwrites the target on Linux.
   */
  static void rename(File from, File to) throws IOException {
    Files.move(from.toPath(), to.toPath());
  }
}
