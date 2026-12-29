#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."; mkdir -p assets
curl -L -o assets/ggml-tiny-q5_1.bin https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny-q5_1.bin
echo "818710568da3ca15689e31a743197b520007872ff9576237bda97bd1b469c3d7  assets/ggml-tiny-q5_1.bin" | sha256sum -c -
