param([string]$From)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$dir = Join-Path $root 'models'
$target = Join-Path $dir 'clip-vision-int8.onnx'
$expected = '583fd1110a514667812fee7d684952aaf82a99b959760c8d7dca7e0ab9839299'
$url = 'https://huggingface.co/Xenova/clip-vit-base-patch32/resolve/6b7c523703ae26e39be4b03774966f8571c7f523/onnx/vision_model_quantized.onnx'

function Test-Model {
    return (Test-Path -LiteralPath $target) -and (Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash -eq $expected
}

if (Test-Model) {
    Write-Output 'Verified local CLIP model.'
    exit 0
}
[void][IO.Directory]::CreateDirectory($dir)
$temp = Join-Path $dir ([Guid]::NewGuid().ToString('N') + '.download')
try {
    if ($From) {
        Copy-Item -LiteralPath $From -Destination $temp
    } else {
        $downloaded = $false
        if (Get-Command gh -ErrorAction SilentlyContinue) {
            & gh release download v1.0.1 --repo LINRUILIU/senzhi --pattern 'clip-vision-int8.onnx' --output $temp
            $downloaded = $LASTEXITCODE -eq 0
        }
        if (!$downloaded) {
            if (Get-Command curl.exe -ErrorAction SilentlyContinue) {
                & curl.exe --fail --location --retry 3 --connect-timeout 20 --output $temp $url
                if ($LASTEXITCODE -ne 0) { throw 'Download failed. Use -From with the model from the portable package.' }
            } else {
                Invoke-WebRequest -UseBasicParsing -Uri $url -OutFile $temp
            }
        }
    }
    if ((Get-FileHash -LiteralPath $temp -Algorithm SHA256).Hash -ne $expected) {
        throw 'Downloaded model failed its SHA-256 check.'
    }
    if (Test-Path -LiteralPath $target) {
        [IO.File]::Replace($temp, $target, [System.Management.Automation.Language.NullString]::Value)
    } else {
        try { [IO.File]::Move($temp, $target) }
        catch { if (!(Test-Model)) { throw } }
    }
    Write-Output 'Verified and installed the CLIP model.'
} finally {
    if (Test-Path -LiteralPath $temp) { Remove-Item -LiteralPath $temp }
}
