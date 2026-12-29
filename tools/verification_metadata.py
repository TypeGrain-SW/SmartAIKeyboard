"""Helps to write gradle/verification-metadata.xml, the checksums of the build's libraries (#872).

Used by .github/workflows/dependency-checksums.yml, see docs/dependency-checksums.md:

  python3 tools/verification_metadata.py empty <file>
      Takes every checksum out and keeps the settings: Gradle only adds to the file, so it starts anew.
  python3 tools/verification_metadata.py complete <file>
      Adds the files of the other systems to what Gradle wrote.
  python3 tools/verification_metadata.py compare <new file> <committed file>
      Says how the two files differ. Exit code 1 when they do.
"""
import hashlib
import re
import sys
import urllib.request
import xml.etree.ElementTree as ElementTree

NAMESPACE = "https://schema.gradle.org/dependency-verification"
ElementTree.register_namespace("", NAMESPACE)
ElementTree.register_namespace("xsi", "http://www.w3.org/2001/XMLSchema-instance")
GOOGLE = "https://dl.google.com/dl/android/maven2"
# Gradle asks only for the file of the system it runs on; this file is written on Linux.
LINUX = "-linux.jar"
OTHER_SYSTEMS = ("-osx.jar", "-windows.jar")


def tag(name):
    return f"{{{NAMESPACE}}}{name}"


def read(path):
    return ElementTree.parse(path)


def write(tree, path):
    ElementTree.indent(tree, "   ")
    with open(path, "wb") as file:
        tree.write(file, encoding="UTF-8", xml_declaration=True)
        file.write(b"\n")


def components(tree):
    return tree.getroot().find(tag("components"))


def empty(path):
    tree = read(path)
    found = components(tree)
    if found is not None:
        tree.getroot().remove(found)
    write(tree, path)


def sha256_of(url):
    with urllib.request.urlopen(url, timeout=120) as answer:
        return hashlib.sha256(answer.read()).hexdigest()


def add_other_systems(tree, sha256=sha256_of):
    """aapt2 is one file per system: next to Linux's, those of Windows and macOS from the same place."""
    for component in components(tree):
        artifacts = {artifact.get("name"): artifact for artifact in component}
        for name in list(artifacts):
            if not re.search(r"[-_.](linux|windows|osx|macos)\b", name):
                continue
            if component.get("group") != "com.android.tools.build" or not name.endswith((LINUX, *OTHER_SYSTEMS)):
                raise SystemExit(f"{name} is made for one system, and tools/verification_metadata.py does not "
                                 "know where the files of the others are")
            if not name.endswith(LINUX):
                continue
            path = "/".join([component.get("group").replace(".", "/"), component.get("name"), component.get("version")])
            for system in OTHER_SYSTEMS:
                other = name.removesuffix(LINUX) + system
                if other in artifacts:
                    continue
                artifact = ElementTree.SubElement(component, tag("artifact"), name=other)
                ElementTree.SubElement(artifact, tag("sha256"), value=sha256(f"{GOOGLE}/{path}/{other}"),
                                       origin="Added by tools/verification_metadata.py")
        component[:] = sorted(component, key=lambda artifact: artifact.get("name"))


def sums(tree):
    """(group, name, version, file) -> its accepted checksums."""
    found = {}
    for component in components(tree) if components(tree) is not None else ():
        for artifact in component:
            key = (component.get("group"), component.get("name"), component.get("version"), artifact.get("name"))
            found[key] = sorted(node.get("value") for node in artifact.iter() if node.get("value"))
    return found


def settings(tree):
    node = tree.getroot().find(tag("configuration"))
    return ElementTree.canonicalize(ElementTree.tostring(node), strip_text=True) if node is not None else ""


def differences(new, committed):
    """Lines that say how the files differ, and whether a file has another checksum than before."""
    new_sums, old_sums = sums(new), sums(committed)
    lines = [f"not in the file yet: {':'.join(key[:3])} {key[3]}" for key in sorted(new_sums.keys() - old_sums.keys())]
    lines += [f"no longer needed: {':'.join(key[:3])} {key[3]}" for key in sorted(old_sums.keys() - new_sums.keys())]
    changed = [key for key in sorted(new_sums.keys() & old_sums.keys()) if new_sums[key] != old_sums[key]]
    lines += [f"ANOTHER CHECKSUM: {':'.join(key[:3])} {key[3]}: committed {', '.join(old_sums[key])}, "
              f"downloaded {', '.join(new_sums[key])}" for key in changed]
    if settings(new) != settings(committed):
        lines.append("the settings at the top differ")
    return lines, bool(changed)


def complete(path, sha256=sha256_of):
    tree = read(path)
    if not sums(tree):
        raise SystemExit(f"{path} has no checksums: Gradle wrote nothing")
    add_other_systems(tree, sha256)
    write(tree, path)


def compare(new_path, committed_path):
    new = read(new_path)
    lines, changed = differences(new, read(committed_path))
    print(f"{len(components(new))} modules, {len(sums(new))} files")
    for line in lines[:200]:
        print(line)
    if len(lines) > 200:
        print(f"and {len(lines) - 200} more")
    if changed:
        print("::error::A file of a version that is already in use has another checksum than the one committed. "
              "A released file never changes: find out why before you take the new checksum.")
    if lines:
        return 1
    print("gradle/verification-metadata.xml has exactly what the build downloads.")
    return 0


def main(arguments):
    if len(arguments) == 2 and arguments[0] == "empty":
        return empty(arguments[1])
    if len(arguments) == 2 and arguments[0] == "complete":
        return complete(arguments[1])
    if len(arguments) == 3 and arguments[0] == "compare":
        return compare(arguments[1], arguments[2])
    sys.exit(__doc__)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
