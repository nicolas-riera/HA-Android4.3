#!/bin/sh
# Subsets Roboto Medium (missing on Android 4.x, used by Home Assistant for titles) to Latin scripts.
# Usage: gen_fonts.sh <Roboto-Medium.ttf> <assets dir>
python -m fontTools.subset "$1" --output-file="$2/roboto_medium.ttf" \
  --unicodes="U+0000-024F,U+0300-036F,U+1E00-1EFF,U+2000-206F,U+20A0-20CF,U+2100-214F,U+2190-21FF,U+2200-22FF" \
  --layout-features='*' --no-hinting --desubroutinize
