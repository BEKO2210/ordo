# SPDX-License-Identifier: GPL-3.0-or-later
"""Belkis's introduction and the uncropped portrait shared by both languages."""

from . import pictures
from .content import GITHUB, PLAY, PORTRAIT_ALT
from .icons import icon


def image_data(p):
    sizes = ("(max-width: 959px) and (max-height: 520px) 42svh, "
             "(max-width: 959px) or (max-aspect-ratio: 4/5) min(89vw, 27rem), "
             "(min-width: 1500px) min(36rem, 68svh), min(39vw, 33.5rem, 68svh)")
    return pictures.candidates(f"{p.root}media/site/belkis-", pictures.variants(1200, 1500), sizes)


def page(p):
    t = p.t
    src, candidates, sizes, w, h = image_data(p)
    support = t("Ordo auf GitHub Sponsors unterstützen", "Support Ordo on GitHub Sponsors")
    review = t("Schreib eine ehrliche Bewertung bei Google Play.", "Write an honest review on Google Play.")
    report = t("Melde einen Fehler oder eine Idee auf GitHub.", "Report a bug or an idea on GitHub.")
    return f'''<article class="wrap space about">
<picture>
<source type="image/avif" srcset="{candidates["avif"]}" sizes="{sizes}">
<img src="{src}.webp" srcset="{candidates["webp"]}" sizes="{sizes}" width="{w}" height="{h}" alt="{PORTRAIT_ALT[p.i]}" fetchpriority="high">
</picture>
<div class="prose">
<h1>{p.heading}</h1>
<p class="lead">{t("38 Jahre alt, Vater von drei Kindern und der Mensch hinter Ordo.", "38 years old, father of three, and the person behind Ordo.")}</p>
<p>{t("Zurzeit arbeite ich im Lager. Ordo entsteht in meiner freien Zeit. Am liebsten würde ich genau das hauptberuflich machen: Programme bauen, die Menschen jeden Tag gern benutzen.", "At the moment I work in a warehouse. Ordo is made in my free time. What I would love to do full time is exactly this: build software people enjoy using every day.")}</p>
<section>
<h2>{t("Was mir wichtig ist", "What matters to me")}</h2>
<p>{t("Ich baue Werkzeuge, die kostenlos sind, deine Daten bei dir lassen und auf dem Gerät laufen, das du schon hast. Keine Werbung, kein Tracking, kein Konto. Der Code ist offen. Jeder kann nachsehen, was Ordo tut.", "I build tools that are free, leave your data with you and run on the device you already own. No ads, no tracking, no account. The code is open. Anyone can check what Ordo does.")}</p>
<p>{t("Ordo baut auf Material Files von Hai Zhang auf. Ohne diese Arbeit gäbe es Ordo nicht.", "Ordo is based on Material Files by Hai Zhang. Without that work there would be no Ordo.")}</p>
</section>
<section>
<h2>{t("Wie Ordo bezahlt wird", "How Ordo is paid for")}</h2>
<p>{t("Testgeräte, Server und die Werkzeuge, mit denen ich arbeite, zahle ich selbst. Dazu gehören auch mehrere KI-Dienste. Das ist jeden Monat ein spürbarer Betrag und für mich gut angelegt.", "I pay for the test devices, the servers and the tools I work with myself. That includes several AI services. It is a noticeable amount every month, and to me it is well spent.")}</p>
<p>{t("Wenn du die Arbeit an Ordo mittragen möchtest, kannst du das über GitHub Sponsors tun. An der App ändert das nichts: Alle bekommen dieselben Funktionen, mit oder ohne Unterstützung.", "If you would like to help carry the work on Ordo, you can do so through GitHub Sponsors. It changes nothing about the app: everyone gets the same features, with or without support.")}</p>
{p.link("https://github.com/sponsors/BEKO2210", support, "btn outline", after=icon("out"))}
</section>
<section>
<h2>{t("Was genauso hilft", "What helps just as much")}</h2>
<ul>
<li>{p.link(PLAY, review)}</li>
<li>{p.link(GITHUB + "/issues", report)}</li>
<li>{t("Zeig Ordo jemandem, der es brauchen kann.", "Show Ordo to someone who could use it.")}</li>
</ul>
</section>
<p class="signoff">{t("Danke, dass du dir die Zeit genommen hast. – Belkis", "Thank you for taking the time. – Belkis")}</p>
</div></article>'''
