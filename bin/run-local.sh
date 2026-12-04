#!/usr/bin/env bash
# 本地直接跑，不需要启动 Flink 集群：
#   ./bin/run-local.sh -c examples/datagen-to-print.yaml -d 20240101
# 原理是把 pom 里的 Flink 依赖（provided 的那些）拼成 classpath 再执行，
# 所以裸 java -cp target/muzimin-flink-1.0.jar 跑不起来是正常的。
set -euo pipefail
cd "$(dirname "$0")/.."

JAR=target/muzimin-flink-1.0.jar
CP_FILE=target/local-classpath.txt

[ -f "$JAR" ] || mvn -B -q -DskipTests package
if [ ! -f "$CP_FILE" ] || [ pom.xml -nt "$CP_FILE" ]; then
  mvn -B -q dependency:build-classpath -Dmdep.includeScope=test -Dmdep.outputFile="$CP_FILE"
fi

JAVA_BIN=java
if [ -n "${JAVA_HOME:-}" ]; then
  JAVA_BIN="$JAVA_HOME/bin/java"
fi

# Flink 1.14 只支持 JDK 8/11，其他版本直接提示
VERSION=$("$JAVA_BIN" -version 2>&1 | head -1)
if ! echo "$VERSION" | grep -qE '"(1\.8|11)[.0-9_]*"'; then
  echo "当前 $VERSION，Flink 1.14 需要 JDK 8 或 11，请设置 JAVA_HOME" >&2
  exit 1
fi

exec "$JAVA_BIN" -cp "$JAR:$(cat "$CP_FILE")" com.muzimin.flink.Application "$@"
