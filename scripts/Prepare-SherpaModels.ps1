param()

$ErrorActionPreference = 'Stop'
$workspace = Split-Path -Parent $PSScriptRoot
$models = Join-Path $workspace 'dist/sherpa'
$package = Join-Path $workspace 'dist/课拾离线语音处理.zip'
$release = 'https://github.com/k2-fsa/sherpa-onnx/releases/download'
$senseVoice = 'sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17'
$speaker = '3dspeaker_speech_eres2net_base_sv_zh-cn_3dspeaker_16k.onnx'
New-Item -ItemType Directory -Force -Path $models | Out-Null

function Save-Model([string] $Name, [string] $Url) {
    $destination = Join-Path $models $Name
    if (Test-Path -LiteralPath $destination -PathType Leaf) {
        return $destination
    }
    $partial = "$destination.part"
    & curl.exe --fail --silent --show-error --location --retry 2 --connect-timeout 15 --continue-at - --output $partial $Url
    if ($LASTEXITCODE -ne 0) {
        throw "下载未完成，可再次运行脚本继续下载 $Name"
    }
    Move-Item -LiteralPath $partial -Destination $destination
    return $destination
}

$asr = Join-Path $models 'model.int8.onnx'
$tokens = Join-Path $models 'tokens.txt'
if (!(Test-Path -LiteralPath $asr -PathType Leaf) -or !(Test-Path -LiteralPath $tokens -PathType Leaf)) {
    $archive = Save-Model 'sensevoice.tar.bz2' "$release/asr-models/$senseVoice.tar.bz2"
    & tar.exe -xf $archive -C $models "$senseVoice/model.int8.onnx" "$senseVoice/tokens.txt"
    if ($LASTEXITCODE -ne 0) { throw "无法读取 $archive" }
    Copy-Item -LiteralPath (Join-Path $models "$senseVoice/model.int8.onnx") -Destination $asr -Force
    Copy-Item -LiteralPath (Join-Path $models "$senseVoice/tokens.txt") -Destination $tokens -Force
}
$vad = Save-Model 'silero_vad.onnx' "$release/asr-models/silero_vad.onnx"
$denoise = Save-Model 'gtcrn_simple.onnx' "$release/speech-enhancement-models/gtcrn_simple.onnx"
$embedding = Save-Model $speaker "$release/speaker-recongition-models/$speaker"
Compress-Archive -LiteralPath @($asr, $tokens, $vad, $denoise, $embedding) -DestinationPath $package -Force
Get-Item -LiteralPath $package
