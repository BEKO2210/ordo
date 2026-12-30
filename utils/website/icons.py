"""Small line drawings shared by the navigation and page links."""
PATHS = {
    "tests": "M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0ZM7 12l3 3 7-7",
    "text": "M5 3h9l5 5v13H5ZM14 3v6h5M9 13h6m-6 4h4",
    "arrow": "M4 12h16m-7-7 7 7-7 7",
    "down": "m6 9 6 6 6-6",
    "out": "M5 19 19 5M6 5h13v13",
    "menu": "M3 6h18M3 12h18M3 18h18",
    "globe": "M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0ZM2 12h20m-6 0c0 5-2 10-4 10s-4-5-4-10 2-10 4-10 4 5 4 10Z",
    "media": "M2 7V5a2 2 0 0 1 2-2h5l3 3h8a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2ZM2 10h20",
    "gallery": "M6 3h12q3 0 3 3v12q0 3-3 3H6q-3 0-3-3V6q0-3 3-3Zm-3 14 5-5 3 3 5-6 5 6M10 8a1.5 1.5 0 1 1-3 0 1.5 1.5 0 0 1 3 0Z",
    "subject": "M3 7V3h4m10 0h4v4M3 17v4h4m10 0h4v-4M15 9a3 3 0 1 1-6 0 3 3 0 1 1 6 0Zm-9 9c1-6 11-6 12 0",
    "cutout": "M5 10a6 6 0 1 1 11-2M9 14V8a1.7 1.7 0 0 1 3.4 0v3l6 1.7q2 .6 1.5 3l-1.6 6H10l-6-7q-1-2 1.2-2.7Z",
    "object": "M8 21l-5-5q-1-1 0-2l11-11q1-1 2 0l5 5q1 1 0 2L10 21H8Zm-1-11 7 7m-4 4h11",
    "detail": "M17 10a7 7 0 1 1-14 0 7 7 0 1 1 14 0Zm-2 5 6 6M7 10h6m-3-3v6",
    "auto": "M17 12a5 5 0 1 1-10 0 5 5 0 1 1 10 0ZM12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5m11 11L19 19M5 19l1.5-1.5m11-11L19 5",
    "spots": "M4 13 13 4a5 5 0 0 1 7 7l-9 9a5 5 0 0 1-7-7Zm3-3 7 7m-4-10 7 7",
    "music": "M9 17V5l12-2v12M9 9l12-2M9 18c0 4-7 5-7 1s7-5 7-1Zm12-2c0 4-7 5-7 1s7-5 7-1Z",
    "video": "M5 4h14q3 0 3 3v10q0 3-3 3H5q-3 0-3-3V7q0-3 3-3ZM10 8.5v7l6-3.5Z",
    "vault": "M6 10h12q2 0 2 2v7q0 2-2 2H6q-2 0-2-2v-7q0-2 2-2ZM7 10V7a5 5 0 0 1 10 0v3m-5 4v3",
    "ai": "m3 18 12-12 3 3L6 21H3ZM12 9l3 3M5 3v5M2.5 5.5h5M19 15v5m-2.5-2.5h5M20 2v3m-1.5-1.5h3",
    "private": "M12 2c3 2 6 3 9 3 0 10-3 14-9 17C6 19 3 15 3 5q4.5 0 9-3Zm-4 10 3 3 5-6",
    "alternative": "M2 7h19l-4-4M22 17H3l4 4",
    "news": "M5 4h14a2 2 0 0 1 2 2v13a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2ZM7 2v4m10-4v4M3 10h18m-13 5h5",
}
PATHS["proof"] = PATHS["video"]
PATHS["offline"] = PATHS["ai"]


def icon(name):
    if name == "play":
        drawing = """<path fill="#00d1ff" d="M3 2.4v19.2L13 12Z"/>
<path fill="#38dd89" d="M3 2.4Q3.5.8 5.2 1.8L17 8.5 13 12Z"/>
<path fill="#ff5154" d="m3 21.6 10-9.6 4 3.5-11.8 6.7Q3.5 23 3 21.6Z"/>
<path fill="#ffd342" d="m13 12 4-3.5 4.2 2.4q1.6 1.1 0 2.2L17 15.5Z"/>"""
    elif name == "github":
        drawing = """<path fill="currentColor" d="M12 .5a11.8 11.8 0 0 0-3.7 23c.6.1.8-.2.8-.6v-2.2c-3.3.7-4-1.4-4-1.4-.5-1.4-1.3-1.8-1.3-1.8-1.1-.7.1-.7.1-.7 1.2.1 1.8 1.3 1.8 1.3 1.1 1.8 2.8 1.3 3.5 1 .1-.8.4-1.3.8-1.6-2.6-.3-5.4-1.3-5.4-5.9 0-1.3.5-2.4 1.2-3.2-.1-.3-.5-1.5 .1-3.2 0 0 1-.3 3.3 1.2a11 11 0 0 1 6 0C17.5 4.9 18.5 5.2 18.5 5.2c.6 1.7.2 2.9.1 3.2.7.8 1.2 1.9 1.2 3.2 0 4.6-2.8 5.6-5.4 5.9.4.4.8 1.1.8 2.2v3.2c0 .4.2.7.8.6A11.8 11.8 0 0 0 12 .5Z"/>"""
    else:
        drawing = f'<path fill="none" stroke="currentColor" stroke-width="1.85" stroke-linecap="round" stroke-linejoin="round" d="{PATHS[name]}"/>'
    return f'<svg class="icon {name}" width="24" height="24" viewBox="0 0 24 24" aria-hidden="true">{drawing}</svg>'
