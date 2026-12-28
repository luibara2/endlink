import pathlib
import re
import shutil
import sys

import markdown

BASE = "https://luibara2.github.io/endlink/"
REPO = "https://github.com/luibara2/endlink"
SITE = pathlib.Path(__file__).resolve().parent
ROOT = SITE.parent

PAGES = [
    {
        "slug": "",
        "source": "site/pages/index.md",
        "nav": "Overview",
        "title": "Endlink: a proxy for Minecraft Bedrock servers",
        "description": "Free, open source proxy for Minecraft Bedrock servers, like Velocity but for Bedrock. Join several servers into one network. Works with vanilla BDS.",
    },
    {
        "slug": "getting-started",
        "source": "docs/GETTING-STARTED.md",
        "nav": "Getting started",
        "title": "How to join several Bedrock servers into one network",
        "description": "Step by step guide: put a hub and a survival Bedrock Dedicated Server behind one address, and let players switch with a command.",
    },
    {
        "slug": "features",
        "source": "site/pages/features.md",
        "nav": "Features",
        "title": "Features and what is tested - Endlink",
        "description": "Server switching, failover, custom packs, NetherNet, version translation and addons for Bedrock networks, with how well each part is tested.",
    },
    {
        "slug": "backends",
        "source": "site/pages/backends.md",
        "nav": "Servers",
        "title": "Vanilla BDS, Endstone and PowerNukkitX behind a proxy - Endlink",
        "description": "Which Bedrock servers work behind Endlink, how to connect them over RakNet or NetherNet, and how to keep them private.",
    },
    {
        "slug": "versions",
        "source": "site/pages/versions.md",
        "nav": "Versions",
        "title": "Bedrock versions that work with Endlink",
        "description": "Which Minecraft Bedrock clients can join which server versions through Endlink, and what was tested.",
    },
    {
        "slug": "addons",
        "source": "site/pages/addons.md",
        "nav": "Addons",
        "title": "Write addons for a Bedrock proxy in Java - Endlink",
        "description": "The Endlink addon API: packets, players, commands, login checks and hot reload for Minecraft Bedrock networks.",
    },
    {
        "slug": "velocity-for-bedrock",
        "source": "site/pages/velocity-for-bedrock.md",
        "nav": "Velocity for Bedrock",
        "title": "Is there a Velocity or BungeeCord for Bedrock servers?",
        "description": "Velocity and BungeeCord connect Java servers. For Bedrock servers there are Endlink and WaterdogPE. What each one is for.",
    },
]
SLUGS = {page["source"]: page["slug"] for page in PAGES}


def section(name):
    text = (ROOT / "README.md").read_text(encoding="utf-8").replace("\r\n", "\n")
    found = re.search(r"^## " + re.escape(name) + r"\n(.*?)(?=^## |\Z)", text, re.S | re.M)
    if not found:
        sys.exit(f"README.md has no section {name}")
    return found.group(1).strip()


def address(slug):
    return BASE + (slug + "/" if slug else "")


def relink(source, html):
    folder = (ROOT / source).parent

    def swap(match):
        attribute, target = match.group(1), match.group(2)
        if source == "README.md" and target.startswith("#"):
            return f'{attribute}="README{target}"'
        if re.match(r"[a-z]+:|#", target):
            return match.group(0)
        path, _, anchor = target.partition("#")
        anchor = "#" + anchor if anchor else ""
        local = (folder / path).resolve()
        if not local.exists():
            sys.exit(f"{source}: {target} does not exist")
        name = local.relative_to(ROOT).as_posix()
        if name in SLUGS:
            return f'{attribute}="{address(SLUGS[name])}{anchor}"'
        if name == "README.md" and anchor:
            return f'{attribute}="README{anchor}"'
        if attribute == "src":
            return f'src="{BASE}images/{local.name}"'
        return f'{attribute}="{REPO}/blob/main/{name}{anchor}"'

    return re.sub(r'\b(href|src)="([^"]*)"', swap, html)


def slugify(value, separator):
    value = re.sub(r"[^\w\- ]", "", value.lower())
    return value.replace(" ", separator)


def render(page):
    source = page["source"]
    text = (ROOT / source).read_text(encoding="utf-8").replace("\r\n", "\n")
    borrowed = []

    def borrow(match):
        borrowed.append(match.group(1))
        return f"@@{len(borrowed) - 1}@@"

    text = re.sub(r"^\{\{(.+?)\}\}$", borrow, text, flags=re.M)
    options = {
        "extensions": ["tables", "fenced_code", "sane_lists", "toc", "attr_list", "md_in_html"],
        "extension_configs": {"toc": {"slugify": slugify}},
    }
    html = relink(source, markdown.markdown(text, **options))
    for index, name in enumerate(borrowed):
        part = relink("README.md", markdown.markdown(section(name), **options))
        html = html.replace(f"<p>@@{index}@@</p>", part)
    html = html.replace("<table>", '<div class="table"><table>').replace("</table>", "</table></div>")
    html = html.replace("<thead>\n<tr>\n<th></th>\n<th></th>\n</tr>\n</thead>\n", "")
    return html


def main(out):
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    shutil.copy(SITE / "style.css", out / "style.css")
    shutil.copytree(SITE / "root", out, dirs_exist_ok=True)
    shutil.copytree(ROOT / "docs" / "images", out / "images")
    shutil.copy(SITE / "card.png", out / "images" / "card.png")
    template = (SITE / "template.html").read_text(encoding="utf-8")
    contents = {page["slug"]: render(page) for page in PAGES}
    anchors = {slug: set(re.findall(r'id="([^"]+)"', html)) for slug, html in contents.items()}

    def settle(slug, html):
        def swap(match):
            anchor = match.group(1)
            if anchor in anchors[slug]:
                return f'href="#{anchor}"'
            if anchor in contents:
                return f'href="{address(anchor)}"'
            for other in ("backends", "versions", "addons", "features"):
                if anchor in anchors[other]:
                    return f'href="{address(other)}#{anchor}"'
            return f'href="{REPO}#{anchor}"'

        return re.sub(r'href="README#([^"]*)"', swap, html)

    for page in PAGES:
        nav = "\n".join(
            '<a href="{}"{}>{}</a>'.format(address(p["slug"]), ' aria-current="page"' if p is page else "", p["nav"])
            for p in PAGES
        )
        values = {
            "title": page["title"],
            "description": page["description"],
            "url": address(page["slug"]),
            "base": BASE,
            "repo": REPO,
            "nav": nav,
            "edit": f'{REPO}/blob/main/{page["source"]}',
            "content": settle(page["slug"], contents[page["slug"]]),
        }
        html = re.sub(r"\{\{(\w+)\}\}", lambda match: values[match.group(1)], template)
        folder = out / page["slug"]
        folder.mkdir(exist_ok=True)
        (folder / "index.html").write_text(html, encoding="utf-8", newline="\n")
    urls = "".join(f"<url><loc>{address(page['slug'])}</loc></url>" for page in PAGES)
    (out / "sitemap.xml").write_text(
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        f'<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">{urls}</urlset>\n',
        encoding="utf-8",
        newline="\n",
    )


main(pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "_site").resolve())
