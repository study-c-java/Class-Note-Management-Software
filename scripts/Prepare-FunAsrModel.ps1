param([string]$Archive)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$modelRoot = Join-Path $root 'dist/sherpa'
$bundle = 'sherpa-onnx-funasr-nano-int8-2025-12-30'
$destination = Join-Path $modelRoot $bundle
$files = @(
    'encoder_adaptor.int8.onnx',
    'llm.int8.onnx',
    'embedding.int8.onnx',
    'Qwen3-0.6B/merges.txt',
    'Qwen3-0.6B/tokenizer.json',
    'Qwen3-0.6B/vocab.json'
)
if (Test-Path -LiteralPath $destination) {
    throw "模型目录已存在。请核对其中的模型或先移走该目录：$destination"
}
if (!$Archive) {
    $Archive = Join-Path $modelRoot 'funasr-nano.tar.bz2'
    if (!(Test-Path -LiteralPath $Archive)) {
        $links = @(
            "https://modelscope.cn/models/csukuangfj/asr-models/resolve/master/$bundle.tar.bz2",
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$bundle.tar.bz2"
        )
        foreach ($link in $links) {
            $partialName = if (([uri]$link).Host -eq 'modelscope.cn') {
                'funasr-modelscope.tar.bz2.part'
            } else {
                'funasr-nano.tar.bz2.part'
            }
            $partial = Join-Path $modelRoot $partialName
            & curl.exe -fL --connect-timeout 20 --retry 2 --continue-at - --output $partial $link
            if ($LASTEXITCODE -eq 0) {
                Move-Item -LiteralPath $partial -Destination $Archive
                break
            }
        }
        if (!(Test-Path -LiteralPath $Archive)) { throw "下载尚未完成。重新运行脚本会继续下载。" }
    }
}
$archivePath = (Resolve-Path -LiteralPath $Archive).Path
$staging = Join-Path $modelRoot ('funasr-extract-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $staging | Out-Null
$members = @($files | ForEach-Object { "$bundle/$_" })
& tar.exe -xf $archivePath -C $staging @members
if ($LASTEXITCODE -ne 0) { throw "模型包解压失败：$archivePath" }
$extracted = Join-Path $staging $bundle
$checksums = @{
    'encoder_adaptor.int8.onnx' = 'F36DEA2E30FBC33B5DB1D7A7265CC976C5E5586C77B042D5ADB1AD27C72DB422'
    'llm.int8.onnx' = 'DFBF9AA3BE41BCCC257587F151E15C63FBE1B549F2B517F5CCD5BDCE3BF4322A'
    'embedding.int8.onnx' = '95E61CD0C9C3B9543339A4CF973C95C116815E745CCC1E0285CBD81F76D18644'
}
foreach ($file in $files) {
    $path = Join-Path $extracted $file
    if (!(Test-Path -LiteralPath $path -PathType Leaf) -or (Get-Item -LiteralPath $path).Length -eq 0) {
        throw "模型包缺少 $file"
    }
    if ($checksums.ContainsKey($file) -and (Get-FileHash -LiteralPath $path).Hash -ne $checksums[$file]) {
        throw "模型文件校验失败：$file"
    }
}
Move-Item -LiteralPath $extracted -Destination $destination
Remove-Item -LiteralPath $staging
Write-Output "Fun-ASR-Nano 已准备完成：$destination"
