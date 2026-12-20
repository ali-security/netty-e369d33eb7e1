"""Print surefire results per module, then every skipped test with its reason.

Runs as the last step of each seal-build job so the summary sits at the end of the log.
Surefire drops the message of a JUnit assumption failure, so for a skip recorded
without a message the reason is read from the test source: the @Ignore on the method,
or the assume*(...) guard that the method, its setup, or its class hierarchy evaluates.
"""
import glob
import os
import re
import sys
import xml.etree.ElementTree as ET
from collections import defaultdict

_SOURCES = {}


def index_sources(module):
    for path in glob.glob(os.path.join(module, "src", "test", "java", "**", "*.java"), recursive=True):
        _SOURCES.setdefault(os.path.splitext(os.path.basename(path))[0], path)


def read(path):
    with open(path, encoding="utf-8", errors="replace") as fh:
        return fh.read()


def class_chain(simple_name):
    chain = []
    while simple_name in _SOURCES and simple_name not in [c for c, _ in chain]:
        text = read(_SOURCES[simple_name])
        chain.append((simple_name, text))
        match = re.search(r"class\s+" + re.escape(simple_name) + r"\b[^{]*?\bextends\s+(\w+)", text)
        if not match:
            break
        simple_name = match.group(1)
    return chain


def method_body(text, method):
    match = re.search(r"(?:public|protected|private)?[\w<>\[\], ]*\s" + re.escape(method) + r"\s*\([^)]*\)[^{;]*\{", text)
    if not match:
        return None, None
    depth, i = 1, match.end()
    while i < len(text) and depth:
        depth += {"{": 1, "}": -1}.get(text[i], 0)
        i += 1
    return match.start(), text[match.start():i]


def ignore_on(text, start):
    head = text[:start].rstrip().splitlines()[-6:]
    for idx, line in enumerate(head):
        if "@Ignore" in line:
            comments = [h.strip() for h in head[:idx] if h.strip().startswith("//")]
            return " ".join(comments + [line.strip()])
    return None


def assumes(fragment):
    return [" ".join(m.split()) for m in re.findall(r"(?:Assume\.)?assume\w+\([^;]*\);", fragment)]


def source_reason(classname, testname):
    simple = classname.rsplit(".", 1)[-1]
    method = re.sub(r"\[.*$", "", testname)
    param = testname[len(method):]
    chain = class_chain(simple)
    if method == classname or method == simple:
        for name, text in chain:
            for guard in assumes(text):
                if re.search(r"OpenSsl|Unsafe|Ocsp|hasUnsafe|isAvailable", guard):
                    return "class-level guard in %s: %s" % (name, guard)
        return None
    for name, text in chain:
        start, body = method_body(text, method)
        if body is None:
            continue
        ignored = ignore_on(text, start)
        if ignored:
            return "upstream marks %s.%s %s" % (name, method, ignored)
        guards = assumes(body)
        if guards:
            notes = [c.strip()[2:].strip() for c in body.splitlines() if c.strip().startswith("//")][:2]
            return "assumption in %s.%s not met: %s %s" % (name, method, "; ".join(guards), " ".join(notes))
        break
    for name, text in chain:
        guards = [g for g in assumes(text) if "maxCapacity" in g or "OpenSsl" in g]
        if guards:
            return "assumption in %s setup not met%s: %s" % (name, param, "; ".join(sorted(set(guards))))
    return None


def main(modules):
    for module in modules:
        index_sources(module)
    grand = [0, 0, 0, 0]
    skipped = defaultdict(list)
    for module in modules:
        totals = [0, 0, 0, 0]
        for report in sorted(glob.glob(os.path.join(module, "target", "surefire-reports", "TEST-*.xml"))):
            root = ET.parse(report).getroot()
            for case in root.iter("testcase"):
                totals[0] += 1
                if case.find("failure") is not None:
                    totals[1] += 1
                elif case.find("error") is not None:
                    totals[2] += 1
                elif case.find("skipped") is not None:
                    totals[3] += 1
                    node = case.find("skipped")
                    cls, name = case.get("classname", ""), case.get("name", "")
                    msg = (node.get("message") or (node.text or "")).strip()
                    if not msg:
                        msg = source_reason(cls, name) or "skipped with no message and no guard found in source"
                    msg = " ".join(msg.split())[:400]
                    skipped[msg].append("%s#%s" % (cls, name))
        passed = totals[0] - totals[1] - totals[2] - totals[3]
        print("[%s] Tests run: %d, Passed: %d, Failures: %d, Errors: %d, Skipped: %d"
              % (module, totals[0], passed, totals[1], totals[2], totals[3]))
        for i in range(4):
            grand[i] += totals[i]
    passed = grand[0] - grand[1] - grand[2] - grand[3]
    print("Skipped tests by reason (%d):" % grand[3])
    for reason, tests in sorted(skipped.items()):
        print("  SKIP reason: %s" % reason)
        for name in sorted(set(tests)):
            print("    - %s" % name)
    print("TOTAL Tests run: %d, Passed: %d, Failures: %d, Errors: %d, Skipped: %d"
          % (grand[0], passed, grand[1], grand[2], grand[3]))


if __name__ == "__main__":
    main(sys.argv[1:])
