# setup-github.ps1
# Automates the creation and setup of the GitHub repository for Ryokai Backend.

$ErrorActionPreference = "Stop"

# Clear host for clean presentation
Clear-Host

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host "    Ryokai Backend - GitHub Repository Setup Assistant    " -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host ""

# Step 1: Verify Git Initialization
Write-Host "[1/4] Verifying local Git repository..." -ForegroundColor Yellow
if (!(Test-Path .git)) {
    Write-Host "Initializing a new Git repository..." -ForegroundColor White
    git init -b main
} else {
    Write-Host "Git repository already initialized." -ForegroundColor Green
}

# Step 2: Check for untracked changes & create initial commit
Write-Host ""
Write-Host "[2/4] Staging and committing files..." -ForegroundColor Yellow
git add .
$status = git status --porcelain
if ($status) {
    Write-Host "Staged untracked changes. Committing..." -ForegroundColor White
    git commit -m "Initial commit: Set up Ryokai Backend workspace, updated README, and .gitignore"
    Write-Host "Commit created successfully." -ForegroundColor Green
} else {
    Write-Host "No new changes to commit." -ForegroundColor Green
}

# Step 3: Check GitHub CLI (gh) authentication
Write-Host ""
Write-Host "[3/4] Checking GitHub Authentication..." -ForegroundColor Yellow

$ghInstalled = $false
try {
    $null = Get-Command gh -ErrorAction SilentlyContinue
    $ghInstalled = $true
} catch {}

$ghAuthenticated = $false
if ($ghInstalled) {
    # Run gh auth status and check exit code
    $null = gh auth status 2>&1
    if ($lastExitCode -eq 0) {
        $ghAuthenticated = $true
    }
}

if ($ghAuthenticated) {
    Write-Host "GitHub CLI (gh) is installed and authenticated." -ForegroundColor Green
    
    # Check if remote already exists in local git config
    $remoteUrl = ""
    try {
        $remoteUrl = git remote get-url origin 2>&1
    } catch {}
    
    if ($remoteUrl) {
        Write-Host "A remote 'origin' is already configured: $remoteUrl" -ForegroundColor Yellow
        $confirmPush = Read-Host "Would you like to try pushing to this remote? (Y/N)"
        if ($confirmPush -eq "Y" -or $confirmPush -eq "y" -or $confirmPush -eq "") {
            Write-Host "Pushing to $remoteUrl..." -ForegroundColor White
            git branch -M main
            git push -u origin main
            Write-Host "Push complete!" -ForegroundColor Green
        }
    } else {
        $repoName = "Ryokai_backend"
        Write-Host "No remote 'origin' is configured." -ForegroundColor Yellow
        $createRepo = Read-Host "Would you like to create a new PRIVATE repository named '$repoName' on your GitHub account? (Y/N)"
        if ($createRepo -eq "Y" -or $createRepo -eq "y" -or $createRepo -eq "") {
            Write-Host "Creating private repository '$repoName' on GitHub..." -ForegroundColor White
            gh repo create $repoName --private --source=. --remote=origin --push
            Write-Host "Repository created and pushed successfully!" -ForegroundColor Green
        }
    }
} else {
    Write-Host "GitHub CLI (gh) is not installed or not authenticated." -ForegroundColor Yellow
    Write-Host "We will configure the remote manually." -ForegroundColor White
    
    # Check current remote
    $remoteUrl = ""
    try {
        $remoteUrl = git remote get-url origin 2>&1
    } catch {}
    
    if (!$remoteUrl) {
        Write-Host ""
        Write-Host "Please follow these manual steps:" -ForegroundColor Cyan
        Write-Host "1. Open your browser and go to: https://github.com/new" -ForegroundColor White
        Write-Host "2. Create a new repository named 'Ryokai_backend' (do NOT initialize it with README or .gitignore)." -ForegroundColor White
        Write-Host "3. Copy the repository URL (e.g., https://github.com/<your-username>/Ryokai_backend.git)." -ForegroundColor White
        
        $inputUrl = Read-Host "4. Paste the URL here"
        if ($inputUrl) {
            git remote add origin $inputUrl
            Write-Host "Remote 'origin' set to: $inputUrl" -ForegroundColor Green
            $remoteUrl = $inputUrl
        }
    } else {
        Write-Host "Existing remote 'origin' configured: $remoteUrl" -ForegroundColor Green
    }
    
    if ($remoteUrl) {
        Write-Host ""
        Write-Host "[4/4] Pushing code to GitHub..." -ForegroundColor Yellow
        Write-Host "Setting main branch and pushing..." -ForegroundColor White
        git branch -M main
        git push -u origin main
        Write-Host "Push complete!" -ForegroundColor Green
    }
}

Write-Host ""
Write-Host "==========================================================" -ForegroundColor Green
Write-Host "    Setup Process Finished Successfully!                  " -ForegroundColor Green
Write-Host "==========================================================" -ForegroundColor Green
