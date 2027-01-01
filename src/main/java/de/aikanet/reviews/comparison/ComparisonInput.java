package de.aikanet.reviews.comparison;

import de.aikanet.reviews.precheck.CheckInput;

record ComparisonInput(CheckInput target, long comparatorId) {

    ComparisonInput {
        if (target.minimum() < CheckInput.DEFAULT_MINIMUM || comparatorId < 1) {
            throw new IllegalArgumentException("Invalid comparison minimum or snapshot ID.");
        }
    }

    static ComparisonInput parse(String[] args) {
        if (args.length == 4) {
            return new ComparisonInput(CheckInput.parse(new String[]{args[0], args[1], args[3]}),
                    CheckInput.parseSnapshotId(args[2]));
        }
        if (args.length == 5) {
            return new ComparisonInput(CheckInput.parse(new String[]{args[0], args[1], args[3], args[4]}),
                    CheckInput.parseSnapshotId(args[2]));
        }
        throw new IllegalArgumentException("Invalid comparison argument count.");
    }
}
