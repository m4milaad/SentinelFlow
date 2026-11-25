#!/usr/bin/env python3
"""Turns the reports of the build into Markdown for the run summary, and enforces what the tools cannot.

  report.py tests <title> <JUnit XML folder or file>...
  report.py jacoco <jacoco.csv>
  report.py vitest <coverage-summary.json>
  report.py static <folder with spotbugsXml.xml, pmd.xml, checkstyle-result.xml>
  report.py new-lines <base commit> <jacoco.xml or lcov.info>  fails when a new line is not covered
  report.py trivy <title> <trivy.json>                         fails on anything that can be fixed
  report.py secrets <gitleaks.sarif>                           fails on any finding

Only the standard library, so it also runs on a developer's machine.
"""
import csv
import glob
import json
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

JAVA = "apps/server/src/main/java/"
DASHBOARD = "apps/dashboard/"
SEVERITIES = ["CRITICAL", "HIGH", "MEDIUM", "LOW", "UNKNOWN"]
MAX_ROWS = 50


def cell(value):
    """Names come from dependencies and file paths: they must not break the table or become HTML."""
    return str(value).replace("&", "&amp;").replace("<", "&lt;").replace("|", "\\|").replace("\n", " ")


def table(header, rows):
    lines = ["| " + " | ".join(header) + " |", "|" + " --- |" * len(header)]
    lines += ["| " + " | ".join(cell(value) for value in row) + " |" for row in rows[:MAX_ROWS]]
    if len(rows) > MAX_ROWS:
        lines.append(f"\n{len(rows) - MAX_ROWS} more are in the report artifact.")
    return "\n".join(lines)


def percent(covered, missed):
    return f"{100 * covered / (covered + missed):.1f}%" if covered + missed else "n/a"


def tests(title, *paths):
    files = [f for p in paths for f in glob.glob(f"{p}/TEST-*.xml") + glob.glob(p) if os.path.isfile(f)]
    total = failed = skipped = 0
    broken = []
    for file in files:
        for suite in ET.parse(file).getroot().iter("testsuite"):
            total += int(suite.get("tests", 0))
            skipped += int(suite.get("skipped", 0))
            failed += int(suite.get("failures", 0)) + int(suite.get("errors", 0))
            broken += [
                (case.get("classname"), case.get("name"))
                for case in suite.iter("testcase")
                if case.find("failure") is not None or case.find("error") is not None
            ]
    if not total:
        return f"### {title}\n\nNo test results were found.", False
    text = f"### {title}\n\n" + table(["Passed", "Failed", "Skipped"], [(total - failed - skipped, failed, skipped)])
    if broken:
        text += "\n\n" + table(["Failed in", "Test"], broken)
    return text, True


def jacoco(path):
    names = ["LINE", "BRANCH", "INSTRUCTION", "METHOD"]
    with open(path, encoding="utf-8") as file:
        rows = list(csv.DictReader(file))
    result = []
    for name in names:
        covered, missed = (sum(int(row[f"{name}_{kind}"]) for row in rows) for kind in ("COVERED", "MISSED"))
        result.append((name.capitalize(), percent(covered, missed), covered, missed))
    # JaCoCo leaves classes out of the CSV totals. A class counts as covered when any of its methods ran.
    covered = sum(int(row["METHOD_COVERED"]) > 0 for row in rows)
    result.append(("Class", percent(covered, len(rows) - covered), covered, len(rows) - covered))
    output("coverage", result[0][1])
    return "### Backend coverage\n\n" + table(["Counted", "Coverage", "Covered", "Missed"], result), True


def vitest(path):
    with open(path, encoding="utf-8") as file:
        total = json.load(file)["total"]
    rows = []
    for name in ("lines", "branches", "statements", "functions"):
        covered, missed = total[name]["covered"], total[name]["total"] - total[name]["covered"]
        rows.append((name.capitalize(), percent(covered, missed), covered, missed))
    output("coverage", rows[0][1])
    return "### Dashboard coverage\n\n" + table(["Counted", "Coverage", "Covered", "Missed"], rows), True


def static(folder):
    def count(file, tag):
        path = os.path.join(folder, file)
        if not os.path.exists(path):
            return "not run"
        return sum(element.tag.rsplit("}")[-1] == tag for element in ET.parse(path).getroot().iter())

    return "### Static analysis\n\n" + table(["Tool", "Findings", "Blocks a merge"], [
        ("SpotBugs", count("spotbugsXml.xml", "BugInstance"), "yes"),
        ("PMD", count("pmd.xml", "violation"), "yes"),
        ("Checkstyle", count("checkstyle-result.xml", "error"), "no, formatting only"),
    ]), True


def changed_lines(diff):
    """File -> numbers of the lines that a `git diff --unified=0` adds."""
    lines, file = {}, None
    for line in diff.splitlines():
        if line.startswith("+++ "):
            file = line[6:] if line.startswith("+++ b/") else None
        elif file and (hunk := re.match(r"@@ -\S+ \+(\d+)(?:,(\d+))? @@", line)):
            start, count = int(hunk[1]), int(hunk[2] or 1)
            lines.setdefault(file, set()).update(range(start, start + count))
    return lines


def line_coverage(path):
    """File -> line number -> covered. A Java line counts only when all of its branches ran."""
    result = {}
    if path.endswith(".xml"):
        for package in ET.parse(path).getroot().iter("package"):
            for source in package.iter("sourcefile"):
                result[f"{JAVA}{package.get('name')}/{source.get('name')}"] = {
                    int(line.get("nr")): line.get("mi") == "0" and line.get("mb") == "0" for line in source.iter("line")
                }
        return result
    file = None
    with open(path, encoding="utf-8") as report:
        for line in report:
            if line.startswith("SF:"):
                file = result.setdefault(DASHBOARD + line[3:].strip().replace("\\", "/"), {})
            elif line.startswith("DA:"):
                number, hits = line[3:].split(",")[:2]
                file[int(number)] = int(hits) > 0
    return result


def new_lines(base, report):
    diff = subprocess.run(
        ["git", "diff", "--unified=0", "--no-color", "--no-ext-diff", f"{base}...HEAD"],
        check=True, capture_output=True, encoding="utf-8",
    ).stdout
    coverage = line_coverage(report)
    known = {file: numbers & coverage[file].keys() for file, numbers in changed_lines(diff).items() if file in coverage}
    total = sum(map(len, known.values()))
    missed = [(file, number) for file in sorted(known) for number in sorted(known[file]) if not coverage[file][number]]
    text = f"### Coverage of new lines\n\n{total - len(missed)} of {total} new or changed lines with code are covered."
    if missed:
        text += "\n\nAdd tests that run these lines, with all of their branches:\n\n" + table(["File", "Line"], missed)
    return text, not missed


def trivy(title, path):
    with open(path, encoding="utf-8") as file:
        results = json.load(file).get("Results") or []
    vulnerabilities = [(v, r["Target"]) for r in results for v in r.get("Vulnerabilities") or []]
    fixable = [(v, target) for v, target in vulnerabilities if v.get("FixedVersion")]
    # The same setting in several objects of one file counts once
    settings = {(m["ID"], r["Target"]): (m, r["Target"])
                for r in results for m in r.get("Misconfigurations") or [] if m["Status"] == "FAIL"}.values()
    serious = [m for m, _ in settings if m["Severity"] in ("CRITICAL", "HIGH")]
    accepted = dict.fromkeys(
        (m["Finding"].get("VulnerabilityID") or m["Finding"].get("ID"), r["Target"], m.get("Statement", ""))
        for r in results for m in r.get("ExperimentalModifiedFindings") or [])

    def order(entry):
        return SEVERITIES.index(entry[0]["Severity"])

    def count(findings, severity):
        return sum(finding["Severity"] == severity for finding, _ in findings)

    rows = [(s.capitalize(), count(fixable, s), count(vulnerabilities, s) - count(fixable, s), count(settings, s)) for s in SEVERITIES]
    parts = [
        f"### {title}",
        table(["Severity", "Vulnerable, fix available", "Vulnerable, no fix yet", "Unsafe setting"], rows),
        "Blocks a merge: every vulnerability with a fix, and unsafe settings that are high or critical.",
    ]
    if vulnerabilities:
        parts.append(table(["Vulnerability", "Severity", "Package", "Installed", "Update to", "Found in"], [
            (v["VulnerabilityID"], v["Severity"], v["PkgName"], v.get("InstalledVersion", ""), v.get("FixedVersion") or "no fix yet", target)
            for v, target in sorted(vulnerabilities, key=order)
        ]))
    if settings:
        parts.append(table(["Setting", "Severity", "File", "What to do"], [
            (m["ID"], m["Severity"], target, m.get("Resolution", "")) for m, target in sorted(settings, key=order)
        ]))
    if accepted:
        parts.append("Accepted for a limited time in `.trivyignore.yaml`:\n\n" + table(["Finding", "File", "Reason"], list(accepted)))
    return "\n\n".join(parts), not fixable and not serious


def secrets(path):
    with open(path, encoding="utf-8") as file:
        found = [result for run in json.load(file)["runs"] for result in run.get("results") or []]
    if not found:
        return "### Secrets\n\nNo credentials were found.", True

    def row(result):
        location = result["locations"][0]["physicalLocation"]
        commit = result.get("partialFingerprints", {}).get("commitSha", "")[:8]
        return result["ruleId"], location["artifactLocation"]["uri"], location["region"]["startLine"], commit

    # Where it is, never what it is
    return (
        "### Secrets\n\nRevoke each credential first: removing it from the code does not make it safe again.\n\n"
        + table(["Rule", "File", "Line", "Commit"], [row(result) for result in found])
    ), False


def output(name, value):
    if path := os.environ.get("GITHUB_OUTPUT"):
        with open(path, "a", encoding="utf-8") as file:
            file.write(f"{name}={value}\n")


COMMANDS = {
    "tests": tests, "jacoco": jacoco, "vitest": vitest, "static": static,
    "new-lines": new_lines, "trivy": trivy, "secrets": secrets,
}

if __name__ == "__main__":
    if len(sys.argv) < 3 or sys.argv[1] not in COMMANDS:
        sys.exit(__doc__)
    markdown, passed = COMMANDS[sys.argv[1]](*sys.argv[2:])
    print(markdown)
    if summary := os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(summary, "a", encoding="utf-8") as file:
            file.write(markdown + "\n\n")
    sys.exit(0 if passed else 1)
