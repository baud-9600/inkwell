#!/usr/bin/env python3
"""
Syncs the InkWell catalog index from forum.mudita.com Community Apps and merges
curated apps, overrides, and exclusions from catalog/extra-apps.json.

Stdlib-only Python 3. Designed to run in GitHub Actions (daily + on push to catalog/)
and locally without third-party dependencies.
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any

FORUM_BASE = "https://forum.mudita.com"
USER_AGENT = "InkWell-CatalogSync/1.0 (+https://github.com/kongeskog/inkwell)"
MAX_CAT_PAGES = 30
MAX_REVIEW_PAGES = 50
HTTP_TIMEOUT = 25

GITHUB_RESERVED = {
    "topics", "explore", "orgs", "users", "search", "settings",
    "marketplace", "sponsors", "features", "pricing", "enterprise", "about",
}

FDROID_PACKAGE_RE = re.compile(r"^/(?:[a-zA-Z_-]+/)?packages/([A-Za-z0-9._]+)/?$")
HEX64_RE = re.compile(r"^[0-9a-f]{64}$")

ALLOWED_OVERRIDE_FIELDS = {
    "name", "category", "apkLink", "apkVersion", "apkChecksum", "description",
    "knownIssues", "screenshotUrls", "iconUrl", "inkappsUrl", "homepageUrl",
    "packageNameHint", "username", "authorIsDeveloper", "mmdDedicated",
}

SNAKE_TO_CAMEL = {
    "apk_link": "apkLink",
    "apk_version": "apkVersion",
    "apk_checksum": "apkChecksum",
    "known_issues": "knownIssues",
    "screenshot_urls": "screenshotUrls",
    "icon_url": "iconUrl",
    "inkapps_url": "inkappsUrl",
    "homepage_url": "homepageUrl",
    "package_name": "packageNameHint",
    "package_name_hint": "packageNameHint",
    "author_is_developer": "authorIsDeveloper",
    "mmd_dedicated": "mmdDedicated",
}


def utc_now_iso() -> str:
    return dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def non_blank(value: Any) -> str | None:
    if value is None:
        return None
    s = str(value).strip()
    return s if s else None


def normalize_checksum(value: Any) -> str | None:
    s = non_blank(value)
    if not s:
        return None
    s = s.lower()
    if s.startswith("sha256:"):
        s = s[len("sha256:"):]
    return s if HEX64_RE.match(s) else None


def opt_float(value: Any) -> float | None:
    if value is None or isinstance(value, bool):
        return None
    try:
        v = float(value)
        if v != v:  # NaN
            return None
        return v
    except (TypeError, ValueError):
        return None


def opt_int(value: Any) -> int | None:
    if value is None or isinstance(value, bool):
        return None
    try:
        return int(value)
    except (TypeError, ValueError):
        return None


def http_get_json(url: str, headers: dict[str, str] | None = None, retries: int = 3) -> Any:
    req_headers = {"User-Agent": USER_AGENT, "Accept": "application/json"}
    if headers:
        req_headers.update(headers)
    last_err: Exception | None = None
    for attempt in range(retries):
        req = urllib.request.Request(url, headers=req_headers, method="GET")
        try:
            with urllib.request.urlopen(req, timeout=HTTP_TIMEOUT) as resp:
                raw = resp.read().decode("utf-8")
                return json.loads(raw)
        except urllib.error.HTTPError as e:
            last_err = e
            if e.code in (429, 500, 502, 503, 504) and attempt + 1 < retries:
                time.sleep(1.5 * (attempt + 1))
                continue
            raise
        except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as e:
            last_err = e
            if attempt + 1 < retries:
                time.sleep(1.5 * (attempt + 1))
                continue
            raise
    assert last_err is not None
    raise last_err


# ---- Mudita Forum mirror ----


def parse_category_page(root: dict[str, Any]) -> tuple[list[dict[str, Any]], str | None]:
    tl = root.get("topic_list") or {}
    more = non_blank(tl.get("more_topics_url"))
    topics_out: list[dict[str, Any]] = []
    for o in tl.get("topics") or []:
        if not isinstance(o, dict):
            continue
        tid = opt_int(o.get("id"))
        if not tid or tid <= 0:
            continue
        topics_out.append({
            "id": tid,
            "slug": str(o.get("slug") or ""),
            "title": str(o.get("title") or ""),
            "views": opt_int(o.get("views")) or 0,
            "postsCount": opt_int(o.get("posts_count")) or 0,
            "likeCount": opt_int(o.get("like_count")) or 0,
            "createdAt": str(o.get("created_at") or ""),
            "lastPostedAt": non_blank(o.get("last_posted_at")),
            "bumpedAt": non_blank(o.get("bumped_at")),
            "apkAppName": non_blank(o.get("apk_app_name")),
            "apkAppCategory": non_blank(o.get("apk_app_category")),
            "apkCommunityAverage": opt_float(o.get("apk_community_average")),
            "apkCommunityPlainAverage": opt_float(o.get("apk_community_plain_average")),
            "apkCommunityCount": opt_int(o.get("apk_community_count")),
            "apkAuthorIsDeveloper": bool(o.get("apk_author_is_developer", False)),
            "apkMmdDedicated": bool(o.get("apk_mmd_dedicated", False)),
            "apkIconUrl": non_blank(o.get("apk_icon_url")),
            "apkInkappsUrl": non_blank(o.get("apk_inkapps_url")),
            "apkLastAccessDate": non_blank(o.get("apk_last_access_date")),
            "apkVersionUpdatedAt": non_blank(o.get("apk_version_updated_at")),
        })
    return topics_out, more


def parse_reviews_page(root: dict[str, Any]) -> tuple[list[dict[str, Any]], int]:
    total = opt_int(root.get("total_count")) or 0
    out: list[dict[str, Any]] = []
    for o in root.get("reviews") or []:
        if not isinstance(o, dict):
            continue
        tid = opt_int(o.get("topic_id"))
        if not tid or tid <= 0:
            continue
        shots = [
            str(u).strip()
            for u in (o.get("screenshot_urls") or [])
            if str(u).strip()
        ]
        out.append({
            "id": opt_int(o.get("id")) or 0,
            "topicId": tid,
            "username": str(o.get("username") or "").strip(),
            "appName": str(o.get("app_name") or "").strip(),
            "appCategory": (str(o.get("app_category") or "").strip().lower() or "other"),
            "apkLink": str(o.get("apk_link") or "").strip(),
            "apkVersion": str(o.get("apk_version") or "").strip(),
            "authorRating": opt_int(o.get("author_rating")),
            "appDescription": str(o.get("app_description") or "").strip(),
            "knownIssues": str(o.get("known_issues") or "").strip(),
            "screenshotUrls": shots,
            "apkChecksum": normalize_checksum(o.get("apk_checksum")),
            "lastAccessDate": non_blank(o.get("last_access_date")),
            "communityAverage": opt_float(o.get("community_average")),
            "communityCount": opt_int(o.get("community_count")) or 0,
            "authorIsDeveloper": bool(o.get("author_is_developer", False)),
            "mmdDedicated": bool(o.get("mmd_dedicated", False)),
            "iconUrl": non_blank(o.get("icon_url")),
            "inkappsUrl": non_blank(o.get("inkapps_url")),
            "createdAt": str(o.get("created_at") or ""),
            "updatedAt": str(o.get("updated_at") or ""),
        })
    return out, total


def join_forum_catalog(topics: list[dict[str, Any]], reviews: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """Inner-joins reviews with live Category 28 topics on topicId (matching ForumApi.joinCatalog)."""
    topic_by_id = {t["id"]: t for t in topics}
    deduped: dict[int, dict[str, Any]] = {}
    for rev in reviews:
        tid = rev["topicId"]
        if tid not in topic_by_id:
            continue
        existing = deduped.get(tid)
        if existing is None or rev["updatedAt"] >= existing["updatedAt"]:
            deduped[tid] = rev

    apps: list[dict[str, Any]] = []
    for tid in sorted(deduped.keys()):
        r = deduped[tid]
        t = topic_by_id[tid]
        apps.append({
            "appKey": f"forum:{tid}",
            "sourceOrigin": "forum",
            "topicId": tid,
            "reviewId": r["id"],
            "slug": t["slug"],
            "name": r["appName"] or t["apkAppName"] or t["title"],
            "category": r["appCategory"] or (t["apkAppCategory"].lower() if t["apkAppCategory"] else "other"),
            "apkLink": r["apkLink"],
            "apkVersion": r["apkVersion"],
            "apkChecksum": r["apkChecksum"],
            "description": r["appDescription"],
            "knownIssues": r["knownIssues"],
            "screenshotUrls": r["screenshotUrls"],
            "iconUrl": r["iconUrl"] or t["apkIconUrl"],
            "inkappsUrl": r["inkappsUrl"] or t["apkInkappsUrl"],
            "homepageUrl": None,
            "packageNameHint": None,
            "username": r["username"],
            "authorRating": r["authorRating"],
            "communityAverage": r["communityAverage"] if r["communityAverage"] is not None else t["apkCommunityAverage"],
            "communityPlainAverage": t["apkCommunityPlainAverage"],
            "communityCount": max(r["communityCount"], t["apkCommunityCount"] or 0),
            "authorIsDeveloper": bool(r["authorIsDeveloper"] or t["apkAuthorIsDeveloper"]),
            "mmdDedicated": bool(r["mmdDedicated"] or t["apkMmdDedicated"]),
            "views": t["views"],
            "postsCount": t["postsCount"],
            "likeCount": t["likeCount"],
            "createdAt": r["createdAt"] or t["createdAt"],
            "updatedAt": max(
                r["updatedAt"] or "",
                t.get("bumpedAt") or "",
                t.get("lastPostedAt") or "",
                t.get("apkVersionUpdatedAt") or "",
                t["createdAt"] or "",
            ),
            "versionUpdatedAt": t["apkVersionUpdatedAt"],
            "lastAccessDate": r["lastAccessDate"] or t["apkLastAccessDate"],
            "isCurated": False,
        })
    return apps


def fetch_forum_catalog() -> list[dict[str, Any]]:
    topics: list[dict[str, Any]] = []
    for cat_page in range(MAX_CAT_PAGES):
        url = f"{FORUM_BASE}/c/sideloaded-apps-ranking/28.json?order=created&page={cat_page}"
        root = http_get_json(url)
        page_topics, more = parse_category_page(root)
        if not page_topics:
            break
        topics.extend(page_topics)
        if not more:
            break
        time.sleep(0.15)

    reviews: list[dict[str, Any]] = []
    for rev_page in range(MAX_REVIEW_PAGES):
        url = f"{FORUM_BASE}/sideloaded-apps/reviews.json?page={rev_page}"
        root = http_get_json(url)
        page_reviews, total = parse_reviews_page(root)
        if not page_reviews:
            break
        reviews.extend(page_reviews)
        if total > 0 and len(reviews) >= total:
            break
        time.sleep(0.15)

    return join_forum_catalog(topics, reviews)


# ---- Upstream release enrichment for curated extra-apps ----


def _is_incompatible_abi(name: str) -> bool:
    if "arm64" in name or "aarch64" in name:
        return False
    return (
        "x86_64" in name
        or "x86-64" in name
        or "amd64" in name
        or bool(re.search(r"(^|[-_.])x86([-_.]|$)", name))
        or "mips" in name
    )


def _is_excluded_variant(name: str) -> bool:
    return "androidtest" in name or bool(
        re.search(r"(^|[-_.])(wear|wearos|watch|androidtv|tv|automotive)([-_.]|$)", name)
    )


def _is_debug_build(name: str) -> bool:
    return bool(re.search(r"(^|[-_.])debug([-_.]|$)", name))


def _is_arm32_only(name: str) -> bool:
    if "arm64" in name or "aarch64" in name or "universal" in name:
        return False
    return (
        "armeabi" in name
        or "armv7" in name
        or "arm32" in name
        or bool(re.search(r"(^|[-_.])v7a([-_.]|$)", name))
    )


def _score_asset_tier(name: str) -> int:
    debug = _is_debug_build(name)
    arm64 = "arm64" in name or "aarch64" in name
    arm32 = _is_arm32_only(name)
    if not debug and arm64:
        return 0
    if not debug and not arm32:
        return 1
    if not debug and arm32:
        return 2
    if debug and arm64:
        return 3
    if debug and not arm32:
        return 4
    return 5


def _score_asset_flavor(name: str) -> int:
    if any(k in name for k in ("foss", "fdroid", "github", "nokey")):
        return 0
    if any(k in name for k in ("release", "signed", "universal")):
        return 1
    if any(k in name for k in ("gms", "play")):
        return 3
    return 2


def pick_best_apk_asset(assets: list[dict[str, Any]]) -> dict[str, Any] | None:
    """Matches Resolver.pickBestApkAsset for Mudita Kompakt (arm64-v8a, Android 12)."""
    compatible = []
    for a in assets:
        name = str(a.get("name") or "").strip()
        url = str(a.get("browser_download_url") or "").strip()
        if not name.lower().endswith(".apk") or not url:
            continue
        lower = name.lower()
        if _is_incompatible_abi(lower) or _is_excluded_variant(lower):
            continue
        compatible.append(a)
    if not compatible:
        return None
    compatible.sort(
        key=lambda a: (
            _score_asset_tier(str(a["name"]).lower()),
            _score_asset_flavor(str(a["name"]).lower()),
            len(str(a["name"])),
            str(a["name"]).lower(),
        )
    )
    return compatible[0]


def normalize_tag_version(tag: str) -> str:
    s = tag.strip()
    m = re.match(r"^[vV](?=\d)(.+)$", s)
    return m.group(1) if m else s


def parse_github_repo(url: str) -> tuple[str, str, str | None] | None:
    parsed = urllib.parse.urlparse(url.strip())
    host = (parsed.hostname or "").lower().removeprefix("www.")
    if host != "github.com":
        return None
    path = parsed.path or ""
    if path.lower().endswith(".apk"):
        return None
    segs = [s for s in path.split("/") if s]
    if len(segs) < 2:
        return None
    owner = segs[0]
    repo = segs[1].removesuffix(".git")
    if owner.lower() in GITHUB_RESERVED or not repo:
        return None
    tag_hint = segs[4] if len(segs) >= 5 and segs[2] == "releases" and segs[3] == "tag" else None
    return owner, repo, tag_hint


def parse_codeberg_repo(url: str) -> tuple[str, str] | None:
    parsed = urllib.parse.urlparse(url.strip())
    host = (parsed.hostname or "").lower().removeprefix("www.")
    if host != "codeberg.org":
        return None
    path = parsed.path or ""
    if path.lower().endswith(".apk"):
        return None
    segs = [s for s in path.split("/") if s]
    if len(segs) < 2:
        return None
    owner = segs[0]
    repo = segs[1].removesuffix(".git")
    return (owner, repo) if repo else None


def parse_fdroid_package(url: str) -> str | None:
    parsed = urllib.parse.urlparse(url.strip())
    host = (parsed.hostname or "").lower().removeprefix("www.")
    if host != "f-droid.org":
        return None
    m = FDROID_PACKAGE_RE.match(parsed.path or "")
    return m.group(1) if m else None


def enrich_curated_from_github(
    owner: str,
    repo: str,
    tag_hint: str | None,
    github_token: str | None,
) -> dict[str, Any]:
    headers = {"Accept": "application/vnd.github+json"}
    if github_token:
        headers["Authorization"] = f"Bearer {github_token.strip()}"

    release: dict[str, Any] | None = None
    urls = [f"https://api.github.com/repos/{owner}/{repo}/releases/latest"]
    if tag_hint:
        urls.append(f"https://api.github.com/repos/{owner}/{repo}/releases/tags/{tag_hint}")

    for u in urls:
        try:
            cand = http_get_json(u, headers=headers, retries=2)
            if isinstance(cand, dict) and not cand.get("draft") and pick_best_apk_asset(cand.get("assets") or []):
                release = cand
                break
        except Exception:
            continue

    if release is None:
        try:
            rels = http_get_json(f"https://api.github.com/repos/{owner}/{repo}/releases?per_page=5", headers=headers, retries=2)
            if isinstance(rels, list):
                prerelease_fallback = None
                for cand in rels:
                    if not isinstance(cand, dict) or cand.get("draft"):
                        continue
                    if not pick_best_apk_asset(cand.get("assets") or []):
                        continue
                    if not cand.get("prerelease"):
                        release = cand
                        break
                    if prerelease_fallback is None:
                        prerelease_fallback = cand
                if release is None:
                    release = prerelease_fallback
        except Exception:
            pass

    enriched: dict[str, Any] = {"homepageUrl": f"https://github.com/{owner}/{repo}"}
    if release is not None:
        asset = pick_best_apk_asset(release.get("assets") or [])
        if asset is not None:
            enriched["apkLink"] = str(asset["browser_download_url"]).strip()
            enriched["apkVersion"] = normalize_tag_version(str(release.get("tag_name") or ""))
            enriched["apkChecksum"] = normalize_checksum(asset.get("digest"))
            published = non_blank(release.get("published_at")) or non_blank(release.get("created_at"))
            if published:
                enriched["versionUpdatedAt"] = published
                enriched["updatedAt"] = published
    try:
        repo_meta = http_get_json(f"https://api.github.com/repos/{owner}/{repo}", headers=headers, retries=1)
        if isinstance(repo_meta, dict):
            desc = non_blank(repo_meta.get("description"))
            if desc:
                enriched["repoDescription"] = desc
            created = non_blank(repo_meta.get("created_at"))
            if created:
                enriched["createdAt"] = created
    except Exception:
        pass
    return enriched


def enrich_curated_from_codeberg(owner: str, repo: str) -> dict[str, Any]:
    enriched: dict[str, Any] = {"homepageUrl": f"https://codeberg.org/{owner}/{repo}"}
    for u in (
        f"https://codeberg.org/api/v1/repos/{owner}/{repo}/releases/latest",
        f"https://codeberg.org/api/v1/repos/{owner}/{repo}/releases?limit=5",
    ):
        try:
            data = http_get_json(u, retries=2)
            candidates = [data] if isinstance(data, dict) else (data if isinstance(data, list) else [])
            for cand in candidates:
                if not isinstance(cand, dict) or cand.get("draft"):
                    continue
                asset = pick_best_apk_asset(cand.get("assets") or [])
                if asset:
                    enriched["apkLink"] = str(asset["browser_download_url"]).strip()
                    enriched["apkVersion"] = normalize_tag_version(str(cand.get("tag_name") or ""))
                    enriched["apkChecksum"] = normalize_checksum(asset.get("digest"))
                    pub = non_blank(cand.get("published_at")) or non_blank(cand.get("created_at"))
                    if pub:
                        enriched["versionUpdatedAt"] = pub
                        enriched["updatedAt"] = pub
                    return enriched
        except Exception:
            continue
    return enriched


def enrich_curated_from_fdroid(package_id: str) -> dict[str, Any]:
    enriched: dict[str, Any] = {
        "packageNameHint": package_id,
        "homepageUrl": f"https://f-droid.org/packages/{package_id}/",
    }
    try:
        data = http_get_json(f"https://f-droid.org/api/v1/packages/{package_id}", retries=2)
        suggested = opt_int(data.get("suggestedVersionCode"))
        if suggested and suggested > 0:
            version_name = str(suggested)
            for p in data.get("packages") or []:
                if isinstance(p, dict) and opt_int(p.get("versionCode")) == suggested:
                    vn = non_blank(p.get("versionName"))
                    if vn:
                        version_name = vn
                    break
            enriched["apkVersion"] = version_name
            enriched["apkLink"] = f"https://f-droid.org/repo/{package_id}_{suggested}.apk"
    except Exception:
        pass
    return enriched


# ---- Merging logic ----


def build_curated_entry(
    raw: dict[str, Any],
    now_iso: str,
    resolve_online: bool = True,
    github_token: str | None = None,
) -> tuple[dict[str, Any], int | None]:
    raw_id = non_blank(raw.get("id"))
    name = non_blank(raw.get("name"))
    apk_link = non_blank(raw.get("apk_link") or raw.get("apkLink"))
    if not raw_id or not name or not apk_link:
        raise ValueError(f"Curated app entry missing required fields (id, name, apk_link): {raw!r}")

    slug = re.sub(r"[^a-z0-9._-]+", "-", raw_id.lower()).strip("-")
    if not slug:
        raise ValueError(f"Invalid curated app id: {raw_id!r}")

    category = (non_blank(raw.get("category")) or "other").lower()
    resolve_release = bool(raw.get("resolve_release", True))
    enriched: dict[str, Any] = {}

    default_username = ""
    gh = parse_github_repo(apk_link)
    cb = parse_codeberg_repo(apk_link)
    fd = parse_fdroid_package(apk_link)

    if gh:
        default_username = gh[0]
        if resolve_online and resolve_release:
            enriched = enrich_curated_from_github(gh[0], gh[1], gh[2], github_token)
        else:
            enriched = {"homepageUrl": f"https://github.com/{gh[0]}/{gh[1]}"}
    elif cb:
        default_username = cb[0]
        if resolve_online and resolve_release:
            enriched = enrich_curated_from_codeberg(cb[0], cb[1])
        else:
            enriched = {"homepageUrl": f"https://codeberg.org/{cb[0]}/{cb[1]}"}
    elif fd:
        if resolve_online and resolve_release:
            enriched = enrich_curated_from_fdroid(fd)
        else:
            enriched = {
                "packageNameHint": fd,
                "homepageUrl": f"https://f-droid.org/packages/{fd}/",
            }

    final_apk_link = enriched.get("apkLink") or apk_link
    explicit_version = non_blank(raw.get("apk_version") or raw.get("apkVersion"))
    explicit_checksum = normalize_checksum(raw.get("apk_checksum") or raw.get("apkChecksum"))
    explicit_desc = non_blank(raw.get("description") or raw.get("app_description"))
    explicit_username = non_blank(raw.get("username"))
    explicit_homepage = non_blank(raw.get("homepage_url") or raw.get("homepageUrl"))
    explicit_pkg = non_blank(raw.get("package_name") or raw.get("packageNameHint"))
    shots = [
        str(u).strip()
        for u in (raw.get("screenshot_urls") or raw.get("screenshotUrls") or [])
        if str(u).strip()
    ]
    replaces_topic_id = opt_int(raw.get("replaces_topic_id") or raw.get("replacesTopicId"))

    created_at = non_blank(raw.get("created_at") or raw.get("createdAt")) or enriched.get("createdAt") or now_iso
    updated_at = non_blank(raw.get("updated_at") or raw.get("updatedAt")) or enriched.get("updatedAt") or created_at
    version_updated_at = non_blank(raw.get("version_updated_at") or raw.get("versionUpdatedAt")) or enriched.get("versionUpdatedAt")

    entry = {
        "appKey": f"curated:{slug}",
        "sourceOrigin": "curated",
        "topicId": None,
        "reviewId": None,
        "slug": slug,
        "name": name,
        "category": category,
        "apkLink": final_apk_link,
        "apkVersion": explicit_version or enriched.get("apkVersion") or "",
        "apkChecksum": explicit_checksum or enriched.get("apkChecksum"),
        "description": explicit_desc or enriched.get("repoDescription") or "",
        "knownIssues": non_blank(raw.get("known_issues") or raw.get("knownIssues")) or "",
        "screenshotUrls": shots,
        "iconUrl": non_blank(raw.get("icon_url") or raw.get("iconUrl")),
        "inkappsUrl": non_blank(raw.get("inkapps_url") or raw.get("inkappsUrl")),
        "homepageUrl": explicit_homepage or enriched.get("homepageUrl"),
        "packageNameHint": explicit_pkg or enriched.get("packageNameHint"),
        "username": explicit_username or default_username,
        "authorRating": opt_int(raw.get("author_rating") or raw.get("authorRating")),
        "communityAverage": opt_float(raw.get("community_average") or raw.get("communityAverage")),
        "communityPlainAverage": opt_float(raw.get("community_plain_average") or raw.get("communityPlainAverage")),
        "communityCount": opt_int(raw.get("community_count") or raw.get("communityCount")) or 0,
        "authorIsDeveloper": bool(raw.get("author_is_developer", raw.get("authorIsDeveloper", True))),
        "mmdDedicated": bool(raw.get("mmd_dedicated", raw.get("mmdDedicated", False))),
        "views": opt_int(raw.get("views")) or 0,
        "postsCount": opt_int(raw.get("posts_count") or raw.get("postsCount")) or 0,
        "likeCount": opt_int(raw.get("like_count") or raw.get("likeCount")) or 0,
        "createdAt": created_at,
        "updatedAt": updated_at,
        "versionUpdatedAt": version_updated_at,
        "lastAccessDate": now_iso if enriched.get("apkLink") else non_blank(raw.get("last_access_date")),
        "isCurated": True,
    }
    return entry, replaces_topic_id


def apply_override(app: dict[str, Any], patch: dict[str, Any]) -> dict[str, Any]:
    out = dict(app)
    for k, v in patch.items():
        camel = SNAKE_TO_CAMEL.get(k, k)
        if camel not in ALLOWED_OVERRIDE_FIELDS:
            continue
        if camel == "apkChecksum":
            out[camel] = normalize_checksum(v)
        elif camel == "category" and v:
            out[camel] = str(v).strip().lower()
        elif camel == "screenshotUrls" and isinstance(v, list):
            out[camel] = [str(u).strip() for u in v if str(u).strip()]
        else:
            out[camel] = v
    return out


def merge_catalog(
    forum_apps: list[dict[str, Any]],
    extra_config: dict[str, Any],
    now_iso: str,
    resolve_online: bool = True,
    github_token: str | None = None,
) -> tuple[list[dict[str, Any]], int, int]:
    excluded: set[int] = {
        tid for tid in (opt_int(x) for x in (extra_config.get("exclude_topic_ids") or []))
        if tid is not None
    }
    raw_overrides = extra_config.get("overrides") or {}
    overrides_by_tid: dict[int, dict[str, Any]] = {}
    if isinstance(raw_overrides, dict):
        for k, v in raw_overrides.items():
            tid = opt_int(k)
            if tid is not None and isinstance(v, dict):
                overrides_by_tid[tid] = v

    curated_entries: list[dict[str, Any]] = []
    seen_curated_keys: set[str] = set()
    replaced_tids: set[int] = set()

    for raw in extra_config.get("apps") or []:
        entry, replaces_tid = build_curated_entry(
            raw,
            now_iso=now_iso,
            resolve_online=resolve_online,
            github_token=github_token,
        )
        if entry["appKey"] in seen_curated_keys:
            raise ValueError(f"Duplicate curated app id: {entry['appKey']}")
        seen_curated_keys.add(entry["appKey"])
        curated_entries.append(entry)
        if replaces_tid is not None:
            replaced_tids.add(replaces_tid)

    merged_forum: list[dict[str, Any]] = []
    for app in forum_apps:
        tid = opt_int(app.get("topicId"))
        if tid is not None and (tid in excluded or tid in replaced_tids):
            continue
        item = dict(app)
        item["sourceOrigin"] = "forum"
        item["isCurated"] = False
        if tid is not None and tid in overrides_by_tid:
            item = apply_override(item, overrides_by_tid[tid])
        merged_forum.append(item)

    merged_forum.sort(key=lambda a: (a.get("topicId") or 0, a.get("appKey") or ""))
    curated_entries.sort(key=lambda a: a["appKey"])
    combined = merged_forum + curated_entries
    return combined, len(merged_forum), len(curated_entries)


def load_previous_forum_apps(prev_path: Path | None) -> tuple[list[dict[str, Any]], str | None]:
    if not prev_path or not prev_path.exists():
        return [], None
    try:
        data = json.loads(prev_path.read_text(encoding="utf-8"))
        apps = [
            a for a in (data.get("apps") or [])
            if isinstance(a, dict) and not a.get("isCurated", False) and a.get("sourceOrigin", "forum") == "forum"
        ]
        prev_synced_at = non_blank(data.get("forum_synced_at")) or non_blank(data.get("generated_at"))
        return apps, prev_synced_at
    except Exception:
        return [], None


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Build InkWell catalog index from Mudita Forum + extra-apps.json")
    parser.add_argument("--extra", type=Path, default=Path("catalog/extra-apps.json"), help="Path to extra-apps.json")
    parser.add_argument("--previous", type=Path, default=None, help="Previous index.json for fallback resilience")
    parser.add_argument("--out", type=Path, required=True, help="Output directory for index.json and summary.json")
    parser.add_argument("--skip-forum", action="store_true", help="Skip live forum fetch and reuse --previous forum apps")
    parser.add_argument("--offline-curated", action="store_true", help="Do not resolve curated GitHub/F-Droid URLs online")
    args = parser.parse_args(argv)

    now_iso = utc_now_iso()
    github_token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN") or None

    if args.extra.exists():
        extra_config = json.loads(args.extra.read_text(encoding="utf-8"))
    else:
        extra_config = {"schema_version": 1, "apps": [], "overrides": {}, "exclude_topic_ids": []}

    prev_forum_apps, prev_synced_at = load_previous_forum_apps(args.previous)

    forum_apps: list[dict[str, Any]] = []
    forum_sync_status = "ok"
    forum_sync_error: str | None = None
    forum_synced_at = now_iso

    if args.skip_forum:
        forum_apps = prev_forum_apps
        forum_sync_status = "skipped_reused_previous"
        forum_synced_at = prev_synced_at or now_iso
    else:
        try:
            forum_apps = fetch_forum_catalog()
            if not forum_apps:
                raise RuntimeError("Mudita Forum returned 0 live apps")
        except Exception as e:
            forum_sync_error = str(e)
            if prev_forum_apps:
                print(f"WARNING: Forum sync failed ({e}); keeping {len(prev_forum_apps)} cached forum apps.", file=sys.stderr)
                forum_apps = prev_forum_apps
                forum_sync_status = "fallback_cached"
                forum_synced_at = prev_synced_at or now_iso
            elif extra_config.get("apps"):
                print(f"WARNING: Forum sync failed ({e}); building curated-only index.", file=sys.stderr)
                forum_apps = []
                forum_sync_status = "curated_only_fallback"
            else:
                print(f"ERROR: Forum sync failed ({e}) and no fallback/curated apps exist.", file=sys.stderr)
                return 1

    combined, forum_count, curated_count = merge_catalog(
        forum_apps=forum_apps,
        extra_config=extra_config,
        now_iso=now_iso,
        resolve_online=not args.offline_curated,
        github_token=github_token,
    )

    # Check if apps content actually changed compared to --previous so Actions can skip no-op commits.
    apps_changed = True
    if args.previous and args.previous.exists():
        try:
            prev_root = json.loads(args.previous.read_text(encoding="utf-8"))
            if prev_root.get("apps") == combined:
                apps_changed = False
        except Exception:
            apps_changed = True

    index_doc: dict[str, Any] = {
        "schema_version": 1,
        "generated_at": now_iso,
        "forum_synced_at": forum_synced_at,
        "forum_sync_status": forum_sync_status,
        "source": "kongeskog/inkwell",
        "stats": {
            "total_apps": len(combined),
            "forum_apps": forum_count,
            "curated_apps": curated_count,
        },
        "apps": combined,
    }
    if forum_sync_error:
        index_doc["forum_sync_error"] = forum_sync_error

    summary_doc: dict[str, Any] = {
        "schema_version": 1,
        "generated_at": now_iso,
        "forum_synced_at": forum_synced_at,
        "forum_sync_status": forum_sync_status,
        "apps_changed": apps_changed,
        "stats": index_doc["stats"],
    }
    if forum_sync_error:
        summary_doc["forum_sync_error"] = forum_sync_error

    args.out.mkdir(parents=True, exist_ok=True)
    (args.out / "index.json").write_text(
        json.dumps(index_doc, indent=2, ensure_ascii=False) + "\n",
        encoding="utf-8",
    )
    (args.out / "summary.json").write_text(
        json.dumps(summary_doc, indent=2, ensure_ascii=False) + "\n",
        encoding="utf-8",
    )

    print(
        f"Synced catalog: {len(combined)} total ({forum_count} forum, {curated_count} curated), "
        f"status={forum_sync_status}, changed={apps_changed}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
