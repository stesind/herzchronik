#!/usr/bin/env python3
"""
Hilfsskript für den GitHub-Actions-Workflow 'Publish F-Droid Repo':
1. write-config: schreibt eine sicher quotierte fdroidserver config.yml (chmod 600).
2. render-site:  erzeugt qr.png + index.html für GitHub Pages mit F-Droid-Link,
                 QR-Code, SHA-256-Fingerabdruck und Direktlink zum neuesten APK.
"""

from __future__ import annotations

import argparse
import html
import json
import os
import pathlib
import re
import subprocess
import sys


def write_config(args: argparse.Namespace) -> None:
    cfg_path = pathlib.Path(args.output)
    cfg_path.parent.mkdir(parents=True, exist_ok=True)
    # JSON-Strings sind gültiges YAML 1.2 und escapen Sonderzeichen in Passwörtern sicher.
    lines = [
        f"repo_url: {json.dumps(args.repo_url)}",
        f"repo_name: {json.dumps(args.repo_name)}",
        f"repo_description: {json.dumps(args.repo_description)}",
        'repo_icon: "icon.png"',
        "archive_older: 0",
        "make_current_version_link: false",
        f"sdk_path: {json.dumps(args.sdk_path)}",
        f"keystore: {json.dumps(args.keystore)}",
        f"repo_keyalias: {json.dumps(args.alias)}",
        f"keystorepass: {json.dumps(os.environ['FDROID_STORE_PASS'])}",
        f"keypass: {json.dumps(os.environ['FDROID_KEY_PASS'])}",
        "",
    ]
    cfg_path.write_text("\n".join(lines), encoding="utf-8")
    os.chmod(cfg_path, 0o600)


def extract_fingerprint(keystore: str, alias: str, store_pass: str) -> str:
    cmd = [
        "keytool",
        "-J-Duser.language=en",
        "-list",
        "-v",
        "-keystore",
        keystore,
        "-alias",
        alias,
        "-storepass",
        store_pass,
    ]
    out = subprocess.check_output(cmd, text=True, stderr=subprocess.STDOUT)
    m = re.search(r"SHA256:\s*([0-9A-Fa-f:]+)", out)
    if not m:
        raise RuntimeError("Could not extract SHA-256 fingerprint from keystore")
    return m.group(1).replace(":", "").upper()


def apk_version_key(path: pathlib.Path) -> tuple[tuple[int, ...], str]:
    m = re.search(r"v(\d+(?:\.\d+)*)", path.name)
    nums = tuple(int(part) for part in m.group(1).split(".")) if m else (0,)
    return (nums, path.name)


def format_fingerprint_grouped(fp: str) -> str:
    return " ".join(fp[i : i + 4] for i in range(0, len(fp), 4))


def render_site(args: argparse.Namespace) -> None:
    site_dir = pathlib.Path(args.site_dir)
    site_dir.mkdir(parents=True, exist_ok=True)

    fp = extract_fingerprint(args.keystore, args.alias, os.environ["FDROID_STORE_PASS"])
    repo_url = args.repo_url.rstrip("/")
    add_url = f"{repo_url}?fingerprint={fp}"
    fdroid_intent_url = add_url.replace("https://", "fdroidrepos://", 1)

    # QR-Code erzeugen
    import qrcode  # type: ignore

    qr = qrcode.QRCode(border=2, box_size=8)
    qr.add_data(add_url)
    qr.make(fit=True)
    img = qr.make_image(fill_color="#0F141B", back_color="#FFFFFF")
    img.save(site_dir / "qr.png")

    # Neuestes APK im repo-Ordner ermitteln (nach SemVer im Dateinamen)
    repo_dir = site_dir / "repo"
    apks = sorted(
        (p for p in repo_dir.glob("*.apk") if p.is_file()),
        key=apk_version_key,
        reverse=True,
    )
    latest_apk_html = ""
    if apks:
        name = html.escape(apks[0].name)
        latest_apk_html = (
            f'<a class="btn btn-secondary" href="repo/{name}">'
            f"Direkt-Download / Direct APK ({name})</a>"
        )

    fp_grouped = html.escape(format_fingerprint_grouped(fp))
    repo_url_esc = html.escape(repo_url)
    add_url_esc = html.escape(add_url)
    intent_esc = html.escape(fdroid_intent_url)
    github_url_esc = html.escape(args.github_url)

    page = f"""<!doctype html>
<html lang="de">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>HerzChronik – F-Droid Repository</title>
  <link rel="icon" type="image/png" href="icon.png" />
  <style>
    :root {{
      --bg: #f5f8fc;
      --card: #ffffff;
      --accent-card: #d9efee;
      --primary: #1565c0;
      --text: #181c22;
      --muted: #444b56;
      --border: #d0dae6;
    }}
    @media (prefers-color-scheme: dark) {{
      :root {{
        --bg: #0f141b;
        --card: #0d2529;
        --accent-card: #1a464d;
        --primary: #a9c7ff;
        --text: #e2e7f0;
        --muted: #c1c9d6;
        --border: #264950;
      }}
    }}
    * {{ box-sizing: border-box; }}
    body {{
      margin: 0;
      font-family: system-ui, -apple-system, Segoe UI, Roboto, sans-serif;
      background: var(--bg);
      color: var(--text);
      line-height: 1.55;
      padding: 24px 16px 48px;
    }}
    main {{ max-width: 720px; margin: 0 auto; }}
    header {{
      display: flex;
      align-items: center;
      gap: 16px;
      margin-bottom: 24px;
    }}
    header img {{
      width: 68px;
      height: 68px;
      border-radius: 16px;
      flex-shrink: 0;
    }}
    h1 {{ margin: 0; font-size: 1.75rem; }}
    .subtitle {{ margin: 4px 0 0; color: var(--muted); font-size: 0.98rem; }}
    .card {{
      background: var(--card);
      border-radius: 18px;
      padding: 20px;
      margin-bottom: 16px;
      box-shadow: 0 2px 10px rgba(0, 0, 0, 0.05);
    }}
    .hero {{
      background: var(--accent-card);
      display: grid;
      grid-template-columns: 1fr auto;
      gap: 20px;
      align-items: center;
    }}
    @media (max-width: 600px) {{
      .hero {{ grid-template-columns: 1fr; text-align: center; }}
      .qr {{ margin: 0 auto; }}
      .actions {{ justify-content: center; }}
    }}
    .qr {{
      background: #ffffff;
      padding: 10px;
      border-radius: 14px;
      width: 196px;
      height: 196px;
    }}
    .qr img {{ width: 100%; height: 100%; display: block; }}
    .actions {{
      display: flex;
      flex-wrap: wrap;
      gap: 10px;
      margin-top: 14px;
    }}
    .btn {{
      display: inline-block;
      padding: 10px 16px;
      border-radius: 999px;
      text-decoration: none;
      font-weight: 600;
      font-size: 0.95rem;
    }}
    .btn-primary {{
      background: var(--primary);
      color: var(--bg);
    }}
    .btn-secondary {{
      border: 1.5px solid var(--primary);
      color: var(--primary);
    }}
    code {{
      display: block;
      background: rgba(127, 127, 127, 0.12);
      padding: 10px 12px;
      border-radius: 10px;
      font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
      font-size: 0.85rem;
      word-break: break-all;
      margin-top: 6px;
    }}
    h2 {{ margin: 0 0 10px; font-size: 1.1rem; }}
    ol {{ margin: 8px 0 0; padding-left: 20px; }}
    li {{ margin-bottom: 6px; }}
    footer {{
      margin-top: 24px;
      text-align: center;
      font-size: 0.88rem;
      color: var(--muted);
    }}
    footer a {{ color: var(--primary); }}
  </style>
</head>
<body>
  <main>
    <header>
      <img src="icon.png" alt="HerzChronik Icon" />
      <div>
        <h1>HerzChronik</h1>
        <p class="subtitle">Offizielles F-Droid-Repository · Official F-Droid Repository</p>
      </div>
    </header>

    <section class="card hero">
      <div>
        <h2>In F-Droid hinzufügen / Add to F-Droid</h2>
        <p>
          Scanne den QR-Code mit <strong>F-Droid</strong>, <strong>Droid-ify</strong> oder
          <strong>Neo Store</strong> – oder tippe auf deinem Android-Gerät direkt auf den Button:
        </p>
        <div class="actions">
          <a class="btn btn-primary" href="{intent_esc}">In F-Droid öffnen / Open in F-Droid</a>
          {latest_apk_html}
        </div>
      </div>
      <div class="qr">
        <a href="{add_url_esc}" title="F-Droid Repo URL">
          <img src="qr.png" alt="QR-Code für das HerzChronik F-Droid-Repository" />
        </a>
      </div>
    </section>

    <section class="card">
      <h2>Manuelle Einrichtung / Manual Setup</h2>
      <p><strong>Repository-URL:</strong></p>
      <code>{repo_url_esc}</code>
      <p style="margin-top: 14px;"><strong>SHA-256 Fingerabdruck / Fingerprint:</strong></p>
      <code>{fp_grouped}</code>
      <ol>
        <li>F-Droid (oder Droid-ify / Neo Store) öffnen → <em>Einstellungen → Paketquellen → +</em>.</li>
        <li>Repository-URL (und optional Fingerabdruck) einfügen und speichern.</li>
        <li>Paketquellen aktualisieren und <strong>HerzChronik</strong> installieren.</li>
      </ol>
    </section>

    <footer>
      <a href="{github_url_esc}">Quellcode auf GitHub (AGPL-3.0-or-later)</a> ·
      <a href="{github_url_esc}/releases">GitHub Releases</a>
    </footer>
  </main>
</body>
</html>
"""
    (site_dir / "index.html").write_text(page, encoding="utf-8")
    print(f"Generated landing page and QR code for {repo_url} (SHA-256: {fp})")


def main() -> int:
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="cmd", required=True)

    p_cfg = sub.add_parser("write-config")
    p_cfg.add_argument("--output", required=True)
    p_cfg.add_argument("--repo-url", required=True)
    p_cfg.add_argument("--repo-name", required=True)
    p_cfg.add_argument("--repo-description", required=True)
    p_cfg.add_argument("--sdk-path", required=True)
    p_cfg.add_argument("--keystore", required=True)
    p_cfg.add_argument("--alias", required=True)

    p_site = sub.add_parser("render-site")
    p_site.add_argument("--site-dir", required=True)
    p_site.add_argument("--repo-url", required=True)
    p_site.add_argument("--github-url", required=True)
    p_site.add_argument("--keystore", required=True)
    p_site.add_argument("--alias", required=True)

    args = parser.parse_args()
    if args.cmd == "write-config":
        write_config(args)
    elif args.cmd == "render-site":
        render_site(args)
    return 0


if __name__ == "__main__":
    sys.exit(main())
