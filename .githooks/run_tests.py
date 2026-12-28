import sys
import unittest


class PassingTestResult(unittest.TextTestResult):
    def __init__(self, stream, descriptions, verbosity):
        super().__init__(stream, descriptions, verbosity)
        self.passing = 0

    def addSuccess(self, test):
        super().addSuccess(test)
        self.passing += 1


if __name__ == "__main__":
    directory, first_pattern, *other_patterns = sys.argv[1:]
    runner = unittest.TextTestRunner(resultclass=PassingTestResult)
    for pattern in (first_pattern, *other_patterns):
        suite = unittest.TestLoader().discover(directory, pattern=pattern)
        if suite.countTestCases() == 0:
            sys.exit(f"No tests found for {pattern} in {directory}.")
        result = runner.run(suite)
        if not result.wasSuccessful():
            sys.exit(1)
        if not result.passing:
            sys.exit(f"No passing tests for {pattern} in {directory}.")
