import sys
import unittest


if __name__ == "__main__":
    directory, first_pattern, *other_patterns = sys.argv[1:]
    tests = unittest.TestSuite()
    for pattern in (first_pattern, *other_patterns):
        suite = unittest.TestLoader().discover(directory, pattern=pattern)
        if suite.countTestCases() == 0:
            sys.exit(f"No tests found for {pattern} in {directory}.")
        tests.addTests(suite)
    sys.exit(0 if unittest.TextTestRunner().run(tests).wasSuccessful() else 1)
