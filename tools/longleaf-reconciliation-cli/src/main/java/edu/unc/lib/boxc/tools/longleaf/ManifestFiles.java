package edu.unc.lib.boxc.tools.longleaf;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/**
 * File helpers which keep large inventories out of heap memory.
 *
 * @author bbpennel
 */
final class ManifestFiles {
    private static final int SORT_CHUNK_SIZE = 100_000;

    private ManifestFiles() {
    }

    static void moveIntoPlace(Path temporary, Path target) throws IOException {
        try {
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static void sortDistinct(Path input, Path output) throws IOException {
        List<Path> chunks = new ArrayList<>();
        List<String> lines = new ArrayList<>(SORT_CHUNK_SIZE);
        try (BufferedReader reader = Files.newBufferedReader(input, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                lines.add(line);
                if (lines.size() == SORT_CHUNK_SIZE) {
                    chunks.add(writeSortedChunk(lines, input.getParent()));
                    lines.clear();
                }
            }
        }
        if (!lines.isEmpty()) {
            chunks.add(writeSortedChunk(lines, input.getParent()));
        }
        if (chunks.isEmpty()) {
            Files.writeString(output, "", StandardCharsets.UTF_8);
            return;
        }
        mergeDistinct(chunks, output);
        for (Path chunk : chunks) {
            Files.deleteIfExists(chunk);
        }
    }

    private static Path writeSortedChunk(List<String> lines, Path directory) throws IOException {
        lines.sort(Comparator.naturalOrder());
        Path chunk = Files.createTempFile(directory, "sort-", ".tmp");
        try (BufferedWriter writer = Files.newBufferedWriter(chunk, StandardCharsets.UTF_8)) {
            String previous = null;
            for (String line : lines) {
                if (!line.equals(previous)) {
                    writer.write(line);
                    writer.newLine();
                    previous = line;
                }
            }
        }
        return chunk;
    }

    private static void mergeDistinct(List<Path> chunks, Path output) throws IOException {
        List<BufferedReader> readers = new ArrayList<>();
        PriorityQueue<ChunkLineReader> chunkReaderQueue = new PriorityQueue<>(Comparator.comparing(ChunkLineReader::line));
        try {
            // Initialize all the chunk readers and read the first line from each so we can start merge sorting
            for (Path chunk : chunks) {
                BufferedReader reader = Files.newBufferedReader(chunk, StandardCharsets.UTF_8);
                readers.add(reader);
                String line = reader.readLine();
                if (line != null) {
                    chunkReaderQueue.add(new ChunkLineReader(reader, line));
                }
            }
            try (BufferedWriter writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8)) {
                String previous = null;
                while (!chunkReaderQueue.isEmpty()) {
                    ChunkLineReader item = chunkReaderQueue.remove();
                    if (!item.line.equals(previous)) {
                        writer.write(item.line);
                        writer.newLine();
                        previous = item.line;
                    }
                    String next = item.reader.readLine();
                    // Re-add chunk reader to the queue if it has more data. Queue is sorted by next line per reader
                    if (next != null) {
                        chunkReaderQueue.add(new ChunkLineReader(item.reader, next));
                    }
                }
            }
        } finally {
            for (BufferedReader reader : readers) {
                reader.close();
            }
        }
    }

    private record ChunkLineReader(BufferedReader reader, String line) {
    }
}
