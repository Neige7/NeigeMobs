"""Verify NeigeMobs skill references, bilingual manuals and public examples without launching a server."""
from pathlib import Path
import re
import sys
from urllib.parse import unquote

SKILL = Path(__file__).resolve().parents[1]
ROOT = SKILL.parents[2]
DOCS = ROOT / "docs"
ENGLISH = DOCS / "i18n/en/docusaurus-plugin-content-docs/current"
RESOURCES = ROOT / "server-plugin/src/main/resources"
JAVA = "pers/neige/mobs"
SYMBOL = re.compile(r"`([a-z0-9-]+):([A-Z]\w*|[\w.]+\.[A-Z]\w*)(?:#(\w+))?`")


def read(path: Path) -> str:
    return path.read_text(encoding="utf-8") if path.is_file() else ""


def has_symbol(module: str, name: str, member: str) -> bool:
    for source in ("main", "modern"):
        path = ROOT / module / "src" / source / "java" / JAVA / (name.replace(".", "/") + ".java")
        if not path.is_file():
            continue
        if not member or re.search(rf"(?m)^    [\w@<>,.? \[\]]+\b{member}\s*(?:\(|=|;)", read(path)):
            return True
    return False


def check_links(page: Path, errors: list[str]) -> set[Path]:
    links = set()
    body = re.sub(r"(?ms)^```.*?^```[ \t]*$", "", read(page))
    for link in re.findall(r"\]\(([^)#\s]+)(?:#[^)]*)?\)", body):
        if "://" in link or link.startswith("mailto:"):
            continue
        path = (page.parent / unquote(link)).resolve()
        if not path.is_relative_to(ROOT) or not path.is_file():
            errors.append(f"Broken link in {page.relative_to(ROOT)}: {link}")
        links.add(path)
    return links


def main() -> int:
    errors = []
    entry = SKILL / "SKILL.md"
    references = sorted((SKILL / "references").glob("*.md"))
    routes = check_links(entry, errors)
    links = routes.copy()
    for page in references:
        if page not in routes:
            errors.append(f"Unlinked skill reference: {page.name}")
        links.update(check_links(page, errors))
    content = "\n".join(read(page) for page in [entry, *references])
    symbols = set(SYMBOL.findall(content))
    for module, name, member in sorted(symbols):
        if not has_symbol(module, name, member):
            errors.append(f"Missing source symbol: {module}:{name}#{member}")

    compiler = ROOT / "server-plugin/src/main/java" / JAVA / "definition/DefinitionCompiler.java"
    mapping = re.search(r"\bDIRS\s*=\s*Map\.of\(([^)]+)\)", read(compiler))
    if not mapping:
        errors.append("Cannot find DefinitionCompiler.DIRS")
    folders = set(re.findall(r'"([a-z-]+)"\s*,\s*"[a-z-]+"', mapping[1])) if mapping else set()
    folders.add("drafts")
    samples = set()
    for folder in sorted(folders | {"schema", "migrations"}):
        if not (RESOURCES / folder).is_dir() or f"`{folder}/`" not in content:
            errors.append(f"Missing resource directory or reference: {folder}/")
        if folder in folders:
            files = set((RESOURCES / folder).rglob("*.yml"))
            if not files:
                errors.append(f"No bundled examples: {folder}/")
            samples.update(files)
    examples = set((ROOT / "examples").rglob("*.yml"))
    for sample in sorted((samples | examples) - links):
        errors.append(f"Missing example link: {sample.relative_to(ROOT)}")

    sidebar = read(DOCS / "sidebars.js")
    groups = re.findall(r"group\([^,]+,\s*\[([^]]*)\]", sidebar)
    ids = set(re.findall(r"""['"]([a-z][\w-]*)['"]""", "\n".join(groups)))
    catalog = read(DOCS / "scripts/catalog.js")
    categories = set(re.findall(r"""(?m)^\s*['"]?([a-z-]+)['"]?:\s*\[""", catalog))
    if categories != folders:
        errors.append(f"Sample catalog mismatch: {sorted(categories ^ folders)}")
    for base in (DOCS, ENGLISH):
        pages = {base / (slug + ".md") for slug in ids}
        linked = {p for p in links if p.parent == base and p.suffix == ".md"}
        for page in sorted(pages ^ linked):
            errors.append(f"Skill/sidebar mismatch: {page.relative_to(ROOT)}")
        for page in sorted(pages):
            check_links(page, errors)
    for slug in sorted(ids):
        chinese = read(DOCS / (slug + ".md")).strip()
        english = read(ENGLISH / (slug + ".md")).strip()
        if not chinese or not english or chinese == english:
            errors.append(f"Missing or untranslated manual: {slug}")

    if not ids or not symbols or not references or not examples:
        errors.append("Missing manual IDs, Java symbols, skill references or example files")
    print(f"{len(symbols)} symbols, {len(folders)} sample directories, {len(samples)} bundled examples, "
          f"{len(examples)} standalone examples, {len(ids)} manual page pairs, {len(errors)} errors")
    for error in errors:
        print(error)
    return int(bool(errors))


if __name__ == "__main__":
    sys.exit(main())
