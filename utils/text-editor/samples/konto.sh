#!/bin/bash
# Ein kleines Konto
set -euo pipefail
summe=0
while IFS=';' read -r text cent; do
  case $text in
    Milch*) echo "Milch: $cent" ;;
    *) echo 'Sonst' ;;
  esac
  summe=$((summe + cent))
done < "${1:-konto.csv}"
if [ "$summe" -gt 100 ]; then echo "$(date +%F) $summe"; fi
