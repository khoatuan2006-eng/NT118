# Mở cổng cho điện thoại gọi được máy chủ trên laptop (chỉ cần chạy 1 lần).
# Cách chạy: chuột phải file này > "Run with PowerShell", hoặc trong PowerShell: .\mo-firewall.ps1
# Script tự xin quyền Administrator nếu cần.

$isAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole(
    [Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $isAdmin) {
    Start-Process powershell -Verb RunAs -ArgumentList "-NoProfile -ExecutionPolicy Bypass -File `"$PSCommandPath`""
    exit
}

$rules = @(
    @{ Name = "NoteCraft server (TCP 3000)";     Protocol = "TCP"; Port = 3000 },
    @{ Name = "NoteCraft tu tim (UDP 41234)";    Protocol = "UDP"; Port = 41234 }
)

foreach ($r in $rules) {
    if (Get-NetFirewallRule -DisplayName $r.Name -ErrorAction SilentlyContinue) {
        Write-Host "Da co: $($r.Name)"
    } else {
        New-NetFirewallRule -DisplayName $r.Name -Direction Inbound -Protocol $r.Protocol `
            -LocalPort $r.Port -Action Allow -Profile Any | Out-Null
        Write-Host "Da mo: $($r.Name)"
    }
}

Write-Host "`nXong. Muon go bo: Remove-NetFirewallRule -DisplayName 'NoteCraft*'"
Read-Host "Nhan Enter de dong"
