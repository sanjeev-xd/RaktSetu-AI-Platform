function Assert-PhaseBackupAcl([string]$Path, [bool]$IsDirectory) {
    $sidType = [System.Security.Principal.SecurityIdentifier]
    $owner = [System.Security.Principal.WindowsIdentity]::GetCurrent().User.Value
    $allowed = @($owner, 'S-1-5-18', 'S-1-5-32-544')
    $acl = Get-Acl -LiteralPath $Path
    $rules = @($acl.GetAccessRules($true, $true, $sidType))
    $principals = @($rules | ForEach-Object { $_.IdentityReference.Value } | Sort-Object -Unique)
    $fullControl = [System.Security.AccessControl.FileSystemRights]::FullControl
    $inheritance = [System.Security.AccessControl.InheritanceFlags]'ContainerInherit, ObjectInherit'
    $invalid = @($rules | Where-Object {
        ($_.AccessControlType -ne 'Allow' -or
            ($_.FileSystemRights -band $fullControl) -ne $fullControl -or
            ($IsDirectory -and ($_.IsInherited -or $_.InheritanceFlags -ne $inheritance -or
                $_.PropagationFlags -ne 'None')))
    })
    if ($acl.GetOwner($sidType).Value -ne $owner -or $rules.Count -ne 3 -or $principals.Count -ne 3 -or
        (Compare-Object -ReferenceObject $allowed -DifferenceObject $principals) -or
        ($IsDirectory -and -not $acl.AreAccessRulesProtected) -or $invalid.Count -ne 0) {
        throw "Unexpected owner or ACL: $Path"
    }
}
