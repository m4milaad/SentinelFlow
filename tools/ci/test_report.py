"""python -m unittest discover -s tools/ci"""
import json
import os
import subprocess
import tempfile
import unittest

import report


class ReportTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.addCleanup(os.chdir, os.getcwd())
        os.chdir(folder.name)

    def write(self, name, content):
        if os.path.dirname(name):
            os.makedirs(os.path.dirname(name), exist_ok=True)
        with open(name, "w", encoding="utf-8") as file:
            file.write(content if isinstance(content, str) else json.dumps(content))
        return name

    def trivy(self, **result):
        return report.trivy("Scan", self.write("trivy.json", {"Results": [{"Target": "pom.xml", **result}]}))

    def test_a_vulnerability_with_a_fix_blocks_at_any_severity(self):
        text, passed = self.trivy(Vulnerabilities=[
            {"VulnerabilityID": "CVE-1", "PkgName": "a", "InstalledVersion": "1", "FixedVersion": "2", "Severity": "LOW"}])
        self.assertFalse(passed)
        self.assertIn("| CVE-1 | LOW | a | 1 | 2 | pom.xml |", text)

    def test_a_vulnerability_without_a_fix_is_shown_and_does_not_block(self):
        text, passed = self.trivy(Vulnerabilities=[{"VulnerabilityID": "CVE-1", "PkgName": "a", "Severity": "CRITICAL"}])
        self.assertTrue(passed)
        self.assertIn("| CVE-1 | CRITICAL | a |  | no fix yet | pom.xml |", text)

    def test_only_serious_unsafe_settings_block(self):
        for severity, expected in (("HIGH", False), ("MEDIUM", True)):
            setting = {"ID": "KSV-1", "Severity": severity, "Status": "FAIL", "Resolution": "Fix | it <b>"}
            text, passed = self.trivy(Misconfigurations=[setting])
            self.assertEqual(passed, expected)
            self.assertIn("Fix \\| it &lt;b>", text)

    def test_an_accepted_finding_stays_visible(self):
        text, passed = self.trivy(ExperimentalModifiedFindings=[{"Finding": {"ID": "KSV-1"}, "Statement": "Why"}])
        self.assertTrue(passed)
        self.assertIn("| KSV-1 | pom.xml | Why |", text)

    def test_a_secret_blocks_and_is_never_shown(self):
        result = {
            "ruleId": "aws", "message": {"text": "TOPSECRET"},
            "locations": [{"physicalLocation": {
                "artifactLocation": {"uri": "a.env"}, "region": {"startLine": 3, "snippet": {"text": "TOPSECRET"}}}}],
        }
        text, passed = report.secrets(self.write("r.sarif", {"runs": [{"results": [result]}]}))
        self.assertFalse(passed)
        self.assertIn("| aws | a.env | 3 |", text)
        self.assertNotIn("TOPSECRET", text)
        self.assertTrue(report.secrets(self.write("r.sarif", {"runs": [{"results": None}]}))[1])

    def test_counts_tests_and_names_the_broken_ones(self):
        self.write("reports/TEST-a.xml", '<testsuite tests="4" failures="1" errors="0" skipped="1">'
                   '<testcase classname="A" name="ok"/><testcase classname="A" name="bad"><failure/></testcase></testsuite>')
        text, _ = report.tests("Backend", "reports", "missing")
        self.assertIn("| 2 | 1 | 1 |", text)
        self.assertIn("| A | bad |", text)

    def test_no_test_results_is_a_failure(self):
        self.assertFalse(report.tests("Backend", "missing")[1])

    def test_new_lines_must_be_covered(self):
        def git(*command):
            subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@localhost", *command], check=True, capture_output=True)

        java, page = "apps/server/src/main/java/p/A.java", "apps/dashboard/src/a.ts"
        git("init")
        self.write(java, "old\nold\n")
        self.write(page, "old\n")
        git("add", ".")
        git("commit", "-m", "1")
        self.write(java, "old\nnew\nnew\nnew\ncomment\n")
        self.write(page, "old\nnew\n")
        git("add", ".")
        git("commit", "-m", "2")

        # Line 1 is old, 2 is covered, 3 ran only one of its branches, 4 did not run, 5 has no code
        jacoco = self.write("jacoco.xml", '<report><package name="p"><sourcefile name="A.java"><line nr="1" mi="1" mb="0"/>'
                            '<line nr="2" mi="0" mb="0"/><line nr="3" mi="0" mb="1"/><line nr="4" mi="2" mb="0"/></sourcefile></package></report>')
        text, passed = report.new_lines("HEAD^1", jacoco)
        self.assertFalse(passed)
        self.assertIn("1 of 3 new", text)
        self.assertIn(f"| {java} | 3 |\n| {java} | 4 |", text)

        self.assertTrue(report.new_lines("HEAD^1", self.write("lcov.info", "SF:src/a.ts\nDA:1,0\nDA:2,5\nend_of_record\n"))[1])
        self.assertFalse(report.new_lines("HEAD^1", self.write("lcov.info", "SF:src\\a.ts\nDA:2,0\nend_of_record\n"))[1])


if __name__ == "__main__":
    unittest.main()
