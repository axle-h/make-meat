#!/bin/bash
# show functions whose header contains any argument, minus allocation/GC noise
for p in "$@"; do awk -v p="$p" '/^###/{on=index($0,p)} on' /tmp/claude-1000/s/482089740469/scratchpad/app.txt; done | grep -vE 'ldurb|tst x16|x28, lsl #32|bl #0x5e[c-f]|-> base0'
