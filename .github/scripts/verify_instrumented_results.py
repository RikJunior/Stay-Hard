#!/usr/bin/env python3
"""Fails unless the instrumented tests REALLY ran: result XMLs exist, enough tests, none failed/errored/skipped."""
import glob, os, sys
import xml.etree.ElementTree as ET

MIN_TESTS = int(sys.argv[1]) if len(sys.argv) > 1 else 62   # DatabaseIntegrity 29 + BackupEngine 31 + Migration 2
API = sys.argv[2] if len(sys.argv) > 2 else "?"
files = sorted(glob.glob("app/build/outputs/androidTest-results/**/TEST-*.xml", recursive=True))
if not files:
    print("::error::No instrumented test result files found: the tests did not run")
    sys.exit(1)

tests = failures = errors = skipped = 0
names = []
for f in files:
    for suite in ET.parse(f).getroot().iter("testsuite"):
        tests += int(suite.get("tests", 0)); failures += int(suite.get("failures", 0))
        errors += int(suite.get("errors", 0)); skipped += int(suite.get("skipped", 0))
    for case in ET.parse(f).getroot().iter("testcase"):
        names.append(case.get("classname", "") + "." + case.get("name", ""))

line = f"API {API}: tests={tests} failures={failures} errors={errors} skipped={skipped} (min required {MIN_TESTS})"
print(line)
summary = os.environ.get("GITHUB_STEP_SUMMARY")
if summary:
    with open(summary, "a") as s:
        s.write(f"### Instrumented tests, {line}\n")
problems = []
if tests < MIN_TESTS: problems.append(f"only {tests} tests ran, expected at least {MIN_TESTS}")
if failures or errors: problems.append(f"{failures} failures, {errors} errors")
if skipped: problems.append(f"{skipped} skipped")
if problems:
    print("::error::Instrumented tests not green: " + "; ".join(problems))
    sys.exit(1)
