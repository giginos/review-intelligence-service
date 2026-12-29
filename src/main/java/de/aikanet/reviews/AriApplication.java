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
            output.println("Usage: java -jar review-intelligence.jar [--help | migrate]");
            output.println("  --help   Show this help and exit.");
            output.println("  migrate  Apply and validate migrations on the selected PostgreSQL database.");
            return 0;
        }
        if (args.length == 1 && "migrate".equals(args[0])) {
            return MigrationCommand.run(System::getenv, output, errors);
        }
        errors.println("Unsupported arguments. Use --help.");
        return 2;
    }
}
