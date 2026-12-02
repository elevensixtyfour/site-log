#!/bin/bash
# Turns docs/Site Log User Guide.docx into a PDF next to it, using the converter inside ONLYOFFICE
# (macOS). GitHub shows the PDF in the browser; the Word file only downloads.
# Run after: node tools/guide/make-guide.js
set -euo pipefail
cd "$(dirname "$0")/../.."
X2T=/Applications/ONLYOFFICE.app/Contents/Resources/converter/x2t
FONTS="$HOME/Library/Application Support/asc.onlyoffice.ONLYOFFICE/data/fonts"
[ -x "$X2T" ] || { echo "ONLYOFFICE isn't installed"; exit 1; }
[ -f "$FONTS/AllFonts.js" ] || { echo "Open ONLYOFFICE once so it builds its font list"; exit 1; }
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
OUT="$PWD/docs/Site Log User Guide.pdf"
cat > "$TMP/task.xml" <<XML
<?xml version="1.0" encoding="utf-8"?>
<TaskQueueDataConvert>
<m_sFileFrom>$PWD/docs/Site Log User Guide.docx</m_sFileFrom>
<m_sFileTo>$TMP/guide.pdf</m_sFileTo>
<m_nFormatTo>513</m_nFormatTo>
<m_sAllFontsPath>$FONTS/AllFonts.js</m_sAllFontsPath>
<m_sFontDir>$FONTS</m_sFontDir>
<m_sTempDir>$TMP</m_sTempDir>
<m_bIsNoBase64>true</m_bIsNoBase64>
</TaskQueueDataConvert>
XML
(cd "$(dirname "$X2T")" && ./x2t "$TMP/task.xml")
mv "$TMP/guide.pdf" "$OUT"
echo "Wrote docs/Site Log User Guide.pdf"
