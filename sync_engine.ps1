# Test the Android engine copy against sibling ../chat-soul self-tests.
# By default this script ONLY verifies app\src\main\python\engine without overwriting Android patches.
# Pass -SyncFromPC explicitly if you intentionally want to copy PC engine/*.py over Android.
param(
    [switch]$SyncFromPC,
    [switch]$SkipTests
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$SrcRoot = Join-Path (Split-Path -Parent $RepoRoot) "chat-soul"
$SrcEngine = Join-Path $SrcRoot "engine"
$AndroidPy = Join-Path $RepoRoot "app\src\main\python"
$DstEngine = Join-Path $AndroidPy "engine"

if ($SyncFromPC) {
    if (-not (Test-Path $SrcEngine)) {
        throw "Source engine not found: $SrcEngine"
    }
    New-Item -ItemType Directory -Force -Path $DstEngine | Out-Null
    Get-ChildItem $SrcEngine -File -Filter "*.py" | Copy-Item -Destination $DstEngine -Force
    Write-Host "Synced engine/*.py from $SrcEngine to $DstEngine"
    Write-Host "NOTE: Re-apply Android adapter patches (config/engine/heartbeat/llm/onebot/outbox/persona/responder/store/telegram/util/vision) before building."
}

if (-not $SkipTests) {
    if (-not (Test-Path $SrcRoot)) {
        throw "Reference PC repo not found: $SrcRoot"
    }
    $pyCmd = (Get-Command python -ErrorAction SilentlyContinue)
    if (-not $pyCmd) {
        throw "python executable not found on PATH"
    }

    $runner = @'
import pathlib, sys

android_py = pathlib.Path(sys.argv[1]).resolve()
pc_root = pathlib.Path(sys.argv[2]).resolve()
script_name = sys.argv[3]

for k in list(sys.modules.keys()):
    if k == "engine" or k.startswith("engine."):
        del sys.modules[k]

sys.path[:] = [str(android_py)] + [p for p in sys.path if p not in (str(android_py), str(pc_root))]
script_path = pc_root / script_name
src = script_path.read_text(encoding="utf-8")
# Force Android engine copy instead of letting PC script shadow sys.path[0]
src = src.replace("sys.path.insert(0, HERE)", "sys.path.append(HERE)")
src = src.replace("sys.path.insert(0, str(HERE))", "sys.path.append(str(HERE))")

print(f"=== Running {script_name} strictly against {android_py} ===")
exec(compile(src, str(script_path), "exec"), {"__name__": "__main__", "__file__": str(script_path)})

import engine
loaded = pathlib.Path(engine.__file__).resolve()
assert loaded.is_relative_to(android_py), f"WRONG ENGINE LOADED: {loaded}"
print(f"[VERIFIED] Loaded engine from: {loaded}")
'@

    $tmpRunner = [System.IO.Path]::Combine([System.IO.Path]::GetTempPath(), "chatsoul_android_verify.py")
    Set-Content -Path $tmpRunner -Value $runner -Encoding UTF8
    try {
        python $tmpRunner $AndroidPy $SrcRoot "修复验证.py"
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
        python $tmpRunner $AndroidPy $SrcRoot "自检.py"
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    } finally {
        Remove-Item -Force -ErrorAction SilentlyContinue $tmpRunner
    }
}
