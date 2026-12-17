#!/usr/bin/env bash
# Preload the fixture models and JARs that OpenRewrite resolves separately from the project build.
set -euo pipefail

scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
plugin=org.apache.maven.plugins:maven-dependency-plugin:3.8.1

write_dependencies() {
  local input=$1 prefix=$2 exclusions=$3
  local group artifact version type key index
  local -A copies=()
  while IFS=: read -r group artifact version type; do
    case "$group" in ''|\#*) continue ;; esac
    key=$group:$artifact
    index=${copies[$key]:-0}
    copies[$key]=$((index + 1))
    # Separate versions of the same artifact to keep Maven from mediating the fixture pins.
    printf '<dependency><groupId>%s</groupId><artifactId>%s</artifactId><version>%s</version><type>%s</type>%s</dependency>\n' \
      "$group" "$artifact" "$version" "${type:-jar}" "$exclusions" >> "$scratch/$prefix-$index.xml"
  done < "$input"
}

write_pom() {
  cat > "$scratch/pom.xml" <<'POM'
<project>
  <modelVersion>4.0.0</modelVersion>
  <groupId>logextract</groupId><artifactId>recipe-fixture-models</artifactId><version>1</version>
  <repositories>
    <repository><id>repo.jenkins-ci.org</id><url>https://repo.jenkins-ci.org/public/</url></repository>
  </repositories>
  <dependencies>
POM
  cat "$1" >> "$scratch/pom.xml"
  printf '%s\n' '  </dependencies>' '</project>' >> "$scratch/pom.xml"
}

# Maven can collect descriptors for legacy WAR types without downloading their binaries.
write_dependencies "$1" model ''
: > "$scratch/collected.log"
for dependencies in "$scratch"/model-*.xml; do
  write_pom "$dependencies"
  mvn -B -ntp -f "$scratch/pom.xml" "$plugin:collect" | tee -a "$scratch/collected.log"
done

# OpenRewrite accepts local JAR-packaged POMs only when the real JAR exists alongside them.
# Resolve direct JAR edges separately to avoid the legacy WAR artifacts in Jenkins test harnesses.
awk '/^\[INFO\]    [^ ]+:[^ ]+:jar:[^ :]+:[^ :]+$/ {
  split($2, coordinate, ":"); print coordinate[1] ":" coordinate[2] ":" coordinate[4]
}' "$scratch/collected.log" > "$scratch/collected-jars.txt"
awk -F: 'NF == 3 && $1 !~ /^#/ { print }' "$1" >> "$scratch/collected-jars.txt"
sort -u "$scratch/collected-jars.txt" > "$scratch/jars.txt"
write_dependencies "$scratch/jars.txt" jar '<exclusions><exclusion><groupId>*</groupId><artifactId>*</artifactId></exclusion></exclusions>'
for dependencies in "$scratch"/jar-*.xml; do
  write_pom "$dependencies"
  mvn -B -ntp -f "$scratch/pom.xml" "$plugin:resolve"
done

# Maven resolves this relocated dependency to xercesImpl. OpenRewrite checks for the
# original JAR before reading its relocation POM, so expose that same binary at both paths.
xerces=/root/.m2/repository/xerces
grep -q '<artifactId>xercesImpl</artifactId>' "$xerces/xerces/2.2.1/xerces-2.2.1.pom"
cp "$xerces/xercesImpl/2.2.1/xercesImpl-2.2.1.jar" "$xerces/xerces/2.2.1/xerces-2.2.1.jar"
