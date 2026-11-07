"""Parse every Kotlin source with tree-sitter and fail on syntax errors.

This is NOT a compiler: it cannot resolve types or catch a wrong API. It catches
unbalanced braces and truncated edits, which is how a bad regex rewrite once
silently deleted five repository flows. Real type checking happens in the
screenshots job, which runs an actual Kotlin compile.
"""
import pathlib
import sys

import tree_sitter_kotlin
from tree_sitter import Language, Parser


def main():
    parser = Parser(Language(tree_sitter_kotlin.language()))
    files = sorted(pathlib.Path("app/src").rglob("*.kt"))
    problems = []

    def walk(node, path):
        if node.type == "ERROR" or node.is_missing:
            problems.append(f"{path}:{node.start_point[0] + 1}: {node.type}")
        for child in node.children:
            walk(child, path)

    for path in files:
        walk(parser.parse(path.read_bytes()).root_node, path)

    print(f"Parsed {len(files)} Kotlin files, {len(problems)} syntax errors")
    for problem in problems:
        print("  " + problem)
    return 1 if problems or not files else 0


if __name__ == "__main__":
    sys.exit(main())
