package de.aikanet.reviews.testing;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;

public final class PackagedCli {

    private PackagedCli() {
    }

    public static Result run(Path directory, Map<String, String> environment, String... arguments) throws Exception {
        return run(directory, null, environment, arguments);
    }

    public static Result run(Path directory, Path input, Map<String, String> environment, String... arguments)
            throws Exception {
        Path output = directory.resolve("stdout");
        Path errors = directory.resolve("stderr");
        ProcessBuilder builder = process(directory, environment, arguments)
                .redirectOutput(output.toFile())
                .redirectError(errors.toFile());
        if (input != null) {
            builder.redirectInput(input.toFile());
        }
        Process process = builder.start();

        try {
            assertTrue(process.waitFor(20, TimeUnit.SECONDS), "CLI did not exit");
            return new Result(process.exitValue(), Files.readString(output), Files.readString(errors));
        } finally {
            process.destroyForcibly();
        }
    }

    public static ProcessBuilder process(Path directory, Map<String, String> environment, String... arguments) {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Path jar = Path.of(System.getProperty("ari.application.jar")).toAbsolutePath();
        var command = new ArrayList<>(List.of(java.toString(), "-Djava.util.logging.SimpleFormatter.format=%5$s%n",
                "-jar", jar.toString()));
        command.addAll(List.of(arguments));
        var builder = new ProcessBuilder(command).directory(directory.toFile());
        builder.environment().keySet().removeIf(key -> key.startsWith("ARI_MIGRATION_"));
        builder.environment().putAll(environment);
        return builder;
    }

    public record Result(int exitCode, String output, String log) {
    }
}
