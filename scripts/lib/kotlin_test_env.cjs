// Kotlin/JVM 测试环境解析：版本跟随项目构建文件，Gradle 缓存缺少精确版本时回退到可用版本。
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const { spawnSync } = require('node:child_process');

const root = path.resolve(__dirname, '..', '..');

function kotlinVersion() {
    if (process.env.KOTLIN_VERSION) return process.env.KOTLIN_VERSION;
    const build = fs.readFileSync(path.join(root, 'build.gradle.kts'), 'utf8');
    const match = build.match(/id\("org\.jetbrains\.kotlin\.plugin\.compose"\)\s+version\s+"([^"]+)"/)
        || build.match(/id\("org\.jetbrains\.kotlin[^"]*"\)\s+version\s+"([^"]+)"/);
    if (!match) throw new Error('Cannot determine the project Kotlin version');
    return match[1];
}

function cacheRoot() {
    return process.env.GRADLE_CACHE || process.argv[2] || path.join(os.homedir(), '.gradle/caches/modules-2/files-2.1');
}

function versionScore(version) {
    return version.split(/[.-]/).map(part => (/^\d+$/.test(part) ? Number(part) : 0));
}

function pickVersion(cache, group, name, preferred) {
    const base = path.join(cache, group, name);
    if (!fs.existsSync(base)) throw new Error('Missing dependency: ' + base);
    const versions = fs.readdirSync(base);
    if (preferred && versions.includes(preferred)) return preferred;
    const sorted = versions.slice().sort((left, right) => {
        const a = versionScore(left);
        const b = versionScore(right);
        for (let index = 0; index < Math.max(a.length, b.length); index++) {
            const delta = (a[index] || 0) - (b[index] || 0);
            if (delta !== 0) return delta;
        }
        return 0;
    });
    if (sorted.length === 0) throw new Error('Missing dependency: ' + base);
    return sorted[sorted.length - 1];
}

function findJar(cache, group, name, preferred) {
    const version = pickVersion(cache, group, name, preferred);
    const directory = path.join(cache, group, name, version);
    for (const hash of fs.readdirSync(directory)) {
        const candidate = path.join(directory, hash, name + '-' + version + '.jar');
        if (fs.existsSync(candidate)) return candidate;
    }
    throw new Error('Missing dependency: ' + directory);
}

/** org.json 不在 Gradle 依赖里：优先 JSON_JAR，其次 scripts/tests/lib，最后从 Maven Central 下载一次。 */
function jsonJar() {
    if (process.env.JSON_JAR) return process.env.JSON_JAR;
    const lib = path.join(root, 'scripts/tests/lib');
    fs.mkdirSync(lib, { recursive: true });
    const target = path.join(lib, 'json-20240303.jar');
    if (fs.existsSync(target) && fs.statSync(target).size > 20000) return target;
    const url = 'https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar';
    const curl = spawnSync('curl', ['-fsSL', '--max-time', '90', url, '-o', target], { encoding: 'utf8' });
    if (curl.error || curl.status !== 0) {
        const powershell = spawnSync('powershell', ['-NoProfile', '-Command',
            "Invoke-WebRequest -Uri '" + url + "' -OutFile '" + target + "' -TimeoutSec 90"],
            { encoding: 'utf8' });
        if (powershell.error || powershell.status !== 0) {
            throw new Error('Cannot download org.json; set JSON_JAR to a local json jar');
        }
    }
    return target;
}

function kotlinClasspath() {
    const cache = cacheRoot();
    const version = kotlinVersion();
    const stdlib = findJar(cache, 'org.jetbrains.kotlin', 'kotlin-stdlib', version);
    const compiler = [
        findJar(cache, 'org.jetbrains.kotlin', 'kotlin-compiler-embeddable', version),
        stdlib,
        findJar(cache, 'org.jetbrains.kotlin', 'kotlin-reflect', version),
        findJar(cache, 'org.jetbrains.kotlin', 'kotlin-script-runtime', version),
        findJar(cache, 'org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm', '1.8.0'),
        findJar(cache, 'org.jetbrains', 'annotations', '13.0')
    ];
    return { version, stdlib, compiler };
}

module.exports = { root, kotlinVersion, cacheRoot, findJar, jsonJar, kotlinClasspath };
