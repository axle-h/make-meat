#!/bin/bash
uv run --no-project --with capstone python -I /tmp/claude-1000/s/482089740469/scratchpad/tools/dartdis.py "$@" | sed -E 's/^([0-9a-f]+): (stp x29, x30, \[x15, #-0x10\]!|mov x29, x15|ldr x16, \[x26, #0x38\]|cmp x15, x16|b.ls .*)$//' | grep -v '^$'
