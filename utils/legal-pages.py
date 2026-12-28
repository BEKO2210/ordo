#!/usr/bin/env python3
# Copyright (c) 2026 Ordo contributors
# SPDX-License-Identifier: GPL-3.0-or-later
"""Writes the legal web pages in docs/ from the texts the app shows (res/values*/legal.xml)."""

# The XML conversion lives in website/legal.py. Use the same template, language
# links and navigation as every other page, including any published videos.
from website.generate_site import write_site


if __name__ == "__main__":
    write_site(legal_only=True)
