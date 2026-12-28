package de.aikanet.reviews;

import java.io.PrintStream;

import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class AriApplication {

    public static void main(String[] args) {
        int exitCode = run(args, System.out, System.err);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(String[] args, PrintStream output, PrintStream errors) {
        if (args.length == 0 || (args.length == 1 && "--help".equals(args[0]))) {
            output.println("Aikanet Review Intelligence (ARI)");
            output.println();
            output.println("Usage: java -jar review-intelligence.jar [--help]");
            output.println("  --help  Show this help and exit.");
            return 0;
        }
        errors.println("Unsupported arguments. Use --help.");
        return 2;
    }
}
