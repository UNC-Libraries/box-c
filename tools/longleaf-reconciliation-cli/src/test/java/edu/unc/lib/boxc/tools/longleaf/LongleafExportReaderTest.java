package edu.unc.lib.boxc.tools.longleaf;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

public class LongleafExportReaderTest {
    private static final String ID = "000000ad-84dd-45cc-be7c-b399eb1a7c7e";
    private final LongleafExportReader reader = new LongleafExportReader();

    @Test
    public void rejectsPathsOutsideTheStorageRoot() {
        assertThrows(IllegalArgumentException.class,
                () -> reader.normalize("/other/00/00/00/ad/" + ID + "/datafs/original_file", "/storage"));
    }

    @Test
    public void rejectsPathsWithoutAllHashAndResourceSegments() {
        assertThrows(IllegalArgumentException.class,
                () -> reader.normalize("/storage/00/00/00/ad/" + ID + "/datafs", "/storage"));
    }

    @Test
    public void rejectsPathsWithInvalidHashSegments() {
        assertThrows(IllegalArgumentException.class,
                () -> reader.normalize("/storage/0/00/00/ad/" + ID + "/datafs/original_file", "/storage"));
        assertThrows(IllegalArgumentException.class,
                () -> reader.normalize("/storage/00/00/00/ff/" + ID + "/datafs/original_file", "/storage"));
    }

    @Test
    public void rejectsPathsWithInvalidUuidsOrResourceComponents() {
        assertThrows(IllegalArgumentException.class,
                () -> reader.normalize("/storage/00/00/00/ad/not-a-uuid/datafs/original_file", "/storage"));
        assertThrows(IllegalArgumentException.class,
                () -> reader.normalize("/storage/00/00/00/ad/" + ID + "//original_file", "/storage"));
    }
}
