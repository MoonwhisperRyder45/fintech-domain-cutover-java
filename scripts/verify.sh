#!/bin/sh
set -eu
rm -rf out
mkdir -p out
javac --release 17 --add-modules jdk.httpserver -d out src/main/java/*.java src/test/java/*.java
java --add-modules jdk.httpserver -cp out PaymentRiskPolicyTest
