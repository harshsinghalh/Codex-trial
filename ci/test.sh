#!/usr/bin/env bash
set -euo pipefail
python3 ci/deps.py linux
mkdir -p classes
javac --release 17 -encoding UTF-8 -classpath 'input/*' -d classes $(find shared windows tests -name '*.java')
java -cp 'classes:input/*' app.voxaegis.SelfTest input/model cache/test.wav
