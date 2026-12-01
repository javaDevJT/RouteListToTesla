"""Exercise the actual composite-action minimizer with synthetic Grype data."""
from pathlib import Path
import json
import os
import subprocess
import tempfile
import textwrap
import unittest

ROOT = Path(__file__).resolve().parents[2]
ACTION = ROOT / '.github/actions/container-security/action.yml'
BASE = 'a' * 40
HEAD = 'b' * 40

def minimizer_script():
    source = ACTION.read_text()
    section = source.split('    - name: Minimize complete reports after the vulnerability gate\n', 1)[1]
    section = section.split('\n    - name:', 1)[0]
    return textwrap.dedent(section.split('      run: |\n', 1)[1])

class RevisionTests(unittest.TestCase):
    def run_minimizer(self, event, head=HEAD, *, high=False):
        with tempfile.TemporaryDirectory() as directory:
            folder = Path(directory)
            reports = folder / 'reports'
            reports.mkdir()
            matches = []
            if high:
                matches.append({'vulnerability': {'id': 'CVE-2099-0001', 'severity': 'High'},
                                'artifact': {'name': 'synthetic-package', 'version': '1.0'}})
            (reports / 'linux-amd64.grype.json').write_text(json.dumps({'matches': matches}))
            environment = dict(os.environ, GITHUB_WORKSPACE=str(ROOT), RUNNER_TEMP=str(folder),
                               GITHUB_OUTPUT=str(folder / 'output'), GITHUB_REPOSITORY='javaDevJT/RouteListToTesla',
                               GITHUB_SHA=BASE, GITHUB_EVENT_NAME=event, SECURITY_PR_HEAD_SHA=head,
                               SECURITY_REPORT_DIRECTORY=str(reports), SECURITY_PLATFORMS='linux/amd64',
                               SECURITY_IMAGE='oci-archive:/synthetic/image.tar')
            result = subprocess.run(['/bin/bash', '-c', minimizer_script()], env=environment,
                                    capture_output=True, text=True, timeout=10)
            output = folder / 'security-high-critical.json'
            return result.returncode, json.loads(output.read_text()) if output.exists() else None

    def test_target_report_uses_built_head(self):
        code, report = self.run_minimizer('pull_request_target')
        self.assertEqual(code, 0)
        self.assertEqual(report['revision'], HEAD)
        self.assertIn('SECURITY_PR_HEAD_SHA: ${{ github.event.pull_request.head.sha }}', ACTION.read_text())

    def test_regular_pull_request_keeps_merge_revision(self):
        code, report = self.run_minimizer('pull_request')
        self.assertEqual(code, 0)
        self.assertEqual(report['revision'], BASE)

    def test_push_keeps_revision_and_high_finding(self):
        code, report = self.run_minimizer('push', high=True)
        self.assertEqual(code, 0)
        self.assertEqual(report['revision'], BASE)
        self.assertEqual(report['reports'][0]['highCriticalCount'], 1)
        self.assertEqual(report['findings'][0]['id'], 'CVE-2099-0001')

    def test_target_without_head_refuses_artifact(self):
        code, report = self.run_minimizer('pull_request_target', head='')
        self.assertNotEqual(code, 0)
        self.assertIsNone(report)

    def test_target_with_invalid_head_refuses_artifact(self):
        code, report = self.run_minimizer('pull_request_target', head='invalid; printf injected')
        self.assertNotEqual(code, 0)
        self.assertIsNone(report)

class ManualBypassTests(unittest.TestCase):
    def publish(self, event='push', ref='refs/heads/main', bypass='false', gate=None):
        with tempfile.TemporaryDirectory() as directory:
            folder = Path(directory)
            reports = folder / 'reports'
            reports.mkdir()
            digest = 'sha256:' + 'c' * 64
            image = 'ghcr.io/javadevjt/routelisttotesla@' + digest
            (reports / 'release-tags.txt').write_text('ghcr.io/javadevjt/routelisttotesla:test\n')
            if gate is not None:
                (reports / 'gate.txt').write_text('linux/amd64 ' + gate + '\n')
                (reports / 'scanned-image.txt').write_text('registry:' + image + '\n')
            binary = folder / 'docker'
            binary.write_text('#!/bin/sh\nprintf "%s\\n" "$*" >> "$DOCKER_CALL_LOG"\n'
                              'case "$*" in *"imagetools inspect"*) printf "%s\\n" "$EXPECTED_DIGEST";; esac\n')
            binary.chmod(0o700)
            calls = folder / 'calls'
            environment = dict(os.environ, PATH=str(folder) + os.pathsep + os.environ['PATH'],
                               DOCKER_CALL_LOG=str(calls), EXPECTED_DIGEST=digest,
                               SECURITY_IMAGE=image, SECURITY_REPORT_DIRECTORY=str(reports),
                               SECURITY_SCAN_BYPASS=bypass, GITHUB_EVENT_NAME=event,
                               GITHUB_REF=ref, GITHUB_SHA=HEAD, GITHUB_RUN_ID='123', GITHUB_ACTOR='fixture')
            result = subprocess.run(['/bin/bash', str(ROOT / '.github/actions/container-security/container-security.sh'),
                                     'publish'], env=environment, capture_output=True, text=True, timeout=10)
            return (result.returncode, calls.read_text() if calls.exists() else '',
                    (reports / 'scan-bypass.txt').exists(),
                    (reports / 'gate.txt').read_text() if (reports / 'gate.txt').exists() else None)

    def test_default_still_requires_successful_scan(self):
        for gate in [None, 'FAIL']:
            code, calls, bypass_record, _ = self.publish(gate=gate)
            self.assertNotEqual(code, 0)
            self.assertEqual(calls, '')
            self.assertFalse(bypass_record)
        code, calls, bypass_record, _ = self.publish(gate='PASS')
        self.assertEqual(code, 0)
        self.assertIn('imagetools create', calls)
        self.assertFalse(bypass_record)

    def test_explicit_manual_main_bypass_preserves_failed_scan(self):
        code, calls, bypass_record, gate = self.publish(event='workflow_dispatch', bypass='true', gate='FAIL')
        self.assertEqual(code, 0)
        self.assertIn('imagetools create', calls)
        self.assertTrue(bypass_record)
        self.assertEqual(gate, 'linux/amd64 FAIL\n')

    def test_bypass_refuses_automatic_or_non_main_builds(self):
        for event, ref in [('push', 'refs/heads/main'), ('schedule', 'refs/heads/main'),
                           ('pull_request_target', 'refs/heads/main'), ('workflow_dispatch', 'refs/heads/other')]:
            code, calls, bypass_record, _ = self.publish(event=event, ref=ref, bypass='true')
            self.assertNotEqual(code, 0)
            self.assertEqual(calls, '')
            self.assertFalse(bypass_record)

if __name__ == '__main__':
    unittest.main()
