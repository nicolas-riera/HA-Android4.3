#!/usr/bin/env python3
"""Extracts the frontend translations used by the app into app/src/main/assets/frontend/<lang>.json.

The strings come from the published home-assistant-frontend wheel matching the targeted Home Assistant
version. Only the needed files are read from the wheel, with HTTP range requests (no full download).

Usage: python tools/gen_frontend_strings.py [frontend_version]
"""
import io
import json
import os
import re
import sys
import urllib.request
import zipfile

VERSION = sys.argv[1] if len(sys.argv) > 1 else "20261028.8"
LANGUAGES = ["en", "fr"]
# Key prefixes kept (everything else is dropped to keep the assets small).
PREFIXES = [
    "panel.",
    "ui.card.home-summary.",
    "ui.card.tile.",
    "ui.card.repairs.",
    "ui.card.updates.",
    "ui.panel.lovelace.strategy.home.",
    "ui.panel.lovelace.strategy.home-area.",
    "ui.panel.lovelace.strategy.home-other-devices.",
    "ui.panel.lovelace.strategy.home_media_players.",
    "ui.panel.lovelace.strategy.light.",
    "ui.panel.lovelace.strategy.security.",
    "ui.panel.lovelace.strategy.climate.",
    "ui.panel.lovelace.strategy.maintenance.",
    "ui.panel.lovelace.strategy.common_controls.",
    "ui.panel.lovelace.menu.search_entities",
    "ui.panel.lovelace.menu.assist",
    "ui.notification_drawer.",
    "ui.sidebar.external_app_configuration",
    "ui.panel.profile.themes.",
    "ui.panel.profile.logout",
    "ui.panel.profile.is_owner",
    "ui.panel.profile.is_admin",
    "ui.panel.profile.current_user",
    "ui.common.search",
    "ui.common.cancel",
    "ui.common.close",
    "ui.common.loading",
    "ui.dialogs.more_info_control.",
    "ui.dialogs.restart.",
    "ui.panel.history.",
    "ui.panel.logbook.",
    "ui.components.logbook.",
    "ui.components.history_charts.",
    "ui.components.date-range-picker.",
    "ui.panel.config.dashboard.",
    "ui.panel.config.devices.caption",
    "ui.panel.config.devices.device_info_heading",
    "ui.panel.config.devices.entities.",
    "ui.panel.config.devices.data_table.",
    "ui.panel.config.devices.picker.search",
    "ui.panel.config.devices.unnamed_device",
    "ui.panel.config.entities.caption",
    "ui.panel.config.entities.picker.search",
    "ui.panel.config.integrations.caption",
    "ui.panel.config.integrations.search",
    "ui.panel.config.integrations.config_entry.devices",
    "ui.panel.config.integrations.config_entry.entities",
    "ui.panel.config.automation.caption",
    "ui.panel.config.automation.picker.",
    "ui.panel.config.scene.caption",
    "ui.panel.config.scene.picker.",
    "ui.panel.config.script.caption",
    "ui.panel.config.script.picker.",
    "ui.panel.config.areas.caption",
    "ui.components.area-picker.area",
    "ui.dialogs.quick-bar.commands.navigation.hardware",
    "ui.panel.config.person.caption",
    "ui.panel.config.logs.",
    "ui.panel.config.info.",
    "ui.panel.config.repairs.caption",
    "ui.panel.config.updates.caption",
    "ui.panel.config.system_dashboard.",
]

OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "frontend")


class HttpFile(io.RawIOBase):
    """A seekable read-only file over HTTP range requests."""

    def __init__(self, url):
        self.url = url
        self.pos = 0
        head = urllib.request.urlopen(urllib.request.Request(url, method="HEAD"))
        self.size = int(head.headers["Content-Length"])

    def seekable(self):
        return True

    def readable(self):
        return True

    def tell(self):
        return self.pos

    def seek(self, offset, whence=0):
        if whence == 0:
            self.pos = offset
        elif whence == 1:
            self.pos += offset
        else:
            self.pos = self.size + offset
        return self.pos

    def readinto(self, buffer):
        if self.pos >= self.size:
            return 0
        end = min(self.pos + len(buffer), self.size) - 1
        req = urllib.request.Request(self.url, headers={"Range": "bytes=%d-%d" % (self.pos, end)})
        data = urllib.request.urlopen(req).read()
        buffer[: len(data)] = data
        self.pos += len(data)
        return len(data)


def main():
    meta = json.load(urllib.request.urlopen("https://pypi.org/pypi/home-assistant-frontend/%s/json" % VERSION))
    url = [u["url"] for u in meta["urls"] if u["filename"].endswith(".whl")][0]
    wheel = zipfile.ZipFile(io.BufferedReader(HttpFile(url), buffer_size=1 << 16))
    os.makedirs(OUT, exist_ok=True)
    for lang in LANGUAGES:
        pattern = re.compile(r"/translations/(?:[a-z-]+/)?%s-[0-9a-f]+\.json$" % re.escape(lang))
        merged = {}
        for name in wheel.namelist():
            if pattern.search(name):
                merged.update(json.loads(wheel.read(name).decode("utf-8")))
        kept = {k: v for k, v in sorted(merged.items()) if any(k.startswith(p) for p in PREFIXES)}
        with open(os.path.join(OUT, lang + ".json"), "w", encoding="utf-8") as f:
            json.dump(kept, f, ensure_ascii=False, separators=(",", ":"))
        print(lang, len(kept), "strings")


if __name__ == "__main__":
    main()
