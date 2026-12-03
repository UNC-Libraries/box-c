package edu.unc.lib.boxc.tools.longleaf;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/**
 * Entry point for Longleaf inventory reconciliation.
 *
 * @author bbpennel
 */
@Command(name = "longleaf-reconciliation", mixinStandardHelpOptions = true,
        subcommands = ReconcileCommand.class)
public class LongleafReconciliationCli implements Runnable {
    @Option(names = { "-c", "--config" }, description = "External properties file.")
    private Path configPath;

    private Properties properties;

    /** Prints command usage when no subcommand is supplied. */
    @Override
    public void run() {
        CommandLine.usage(this, System.out);
    }

    String configuration(String key, String commandValue, String defaultValue) throws IOException {
        if (commandValue != null) {
            return commandValue;
        }
        return loadProperties().getProperty(key, defaultValue);
    }

    private Properties loadProperties() throws IOException {
        if (properties != null) {
            return properties;
        }
        properties = new Properties();
        if (configPath != null) {
            try (InputStream stream = Files.newInputStream(configPath)) {
                properties.load(stream);
            }
        }
        return properties;
    }

    /**
     * Executes the Picocli command line and returns its exit code to the operating system.
     *
     * @param args command-line arguments.
     */
    public static void main(String[] args) {
        System.exit(new CommandLine(new LongleafReconciliationCli()).execute(args));
    }
}
