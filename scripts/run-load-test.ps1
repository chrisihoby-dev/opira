[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [ValidateSet(
        "1", "search", "search-suite",
        "2", "erroneous", "erroneous-suite",
        "3", "admin", "admin-suite", "admin-update",
        "4", "all", "full",
        "search-smoke", "search-load", "search-stress",
        "erroneous-smoke", "erroneous-load", "erroneous-stress",
        "admin-smoke", "admin-load", "admin-stress",
        "smoke", "load", "stress",
        "5", "exit", ""
    )]
    [string]$Simulation = "",

    [Parameter(Position = 1)]
    [string]$BaseUrl = "http://localhost:8083"
)

$ErrorActionPreference = "Stop"

$HealthCheckEndpoint = "/api.json"

# Interactive prompt if no simulation argument provided
if ([string]::IsNullOrWhiteSpace($Simulation)) {
    Write-Host "=====================================================" -ForegroundColor Cyan
    Write-Host "               Opira Load Test Runner                " -ForegroundColor Cyan
    Write-Host "=====================================================" -ForegroundColor Cyan
    Write-Host "Select a test suite to run:"
    Write-Host "  [1] Book Search Suite            (Smoke -> Load -> Stress)" -ForegroundColor Green
    Write-Host "  [2] Erroneous Book Search Suite  (Smoke -> Load -> Stress, JWT Admin)" -ForegroundColor Yellow
    Write-Host "  [3] Admin User Update Suite      (Smoke -> Load -> Stress, JWT Admin)" -ForegroundColor Blue
    Write-Host "  [4] All Suites (Full Audit)      (Runs all test suites sequentially)" -ForegroundColor Magenta
    Write-Host "  [5] Exit" -ForegroundColor DarkGray
    Write-Host ""
    $Choice = Read-Host "Enter your choice [1-5] (default: 1)"
    if ([string]::IsNullOrWhiteSpace($Choice)) {
        $Choice = "1"
    }
    $Simulation = $Choice
}

$SimulationsToRun = @()

switch ($Simulation.ToLower()) {
    { $_ -in "1", "search", "search-suite" } {
        $SimulationsToRun = @(
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.bookSearch.simulations.BookSearchSmokeSimulation"; Name = "Book Search - Smoke Test" },
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.bookSearch.simulations.BookSearchLoadSimulation"; Name = "Book Search - Load Test" },
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.bookSearch.simulations.BookSearchStressSimulation"; Name = "Book Search - Stress Test" }
        )
    }
    { $_ -in "2", "erroneous", "erroneous-suite" } {
        $SimulationsToRun = @(
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookSmokeSimulation"; Name = "Erroneous Books - Smoke Test (Secured Admin)" },
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookLoadSimulation"; Name = "Erroneous Books - Load Test (Secured Admin)" },
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookStressSimulation"; Name = "Erroneous Books - Stress Test (Secured Admin)" }
        )
    }
    { $_ -in "3", "admin", "admin-suite", "admin-update" } {
        $SimulationsToRun = @(
            [PSCustomObject]@{ Class = "org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateSmokeSimulation"; Name = "Admin User Update - Smoke Test (Secured Admin)" },
            [PSCustomObject]@{ Class = "org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateLoadSimulation"; Name = "Admin User Update - Load Test (Secured Admin)" },
            [PSCustomObject]@{ Class = "org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateStressSimulation"; Name = "Admin User Update - Stress Test (Secured Admin)" }
        )
    }
    { $_ -in "4", "all", "full" } {
        $SimulationsToRun = @(
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.bookSearch.simulations.BookSearchSmokeSimulation"; Name = "Book Search - Smoke Test" },
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.bookSearch.simulations.BookSearchLoadSimulation"; Name = "Book Search - Load Test" },
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.bookSearch.simulations.BookSearchStressSimulation"; Name = "Book Search - Stress Test" },
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookSmokeSimulation"; Name = "Erroneous Books - Smoke Test (Secured Admin)" },
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookLoadSimulation"; Name = "Erroneous Books - Load Test (Secured Admin)" },
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookStressSimulation"; Name = "Erroneous Books - Stress Test (Secured Admin)" },
            [PSCustomObject]@{ Class = "org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateSmokeSimulation"; Name = "Admin User Update - Smoke Test (Secured Admin)" },
            [PSCustomObject]@{ Class = "org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateLoadSimulation"; Name = "Admin User Update - Load Test (Secured Admin)" },
            [PSCustomObject]@{ Class = "org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateStressSimulation"; Name = "Admin User Update - Stress Test (Secured Admin)" }
        )
    }
    { $_ -in "smoke", "search-smoke" } {
        $SimulationsToRun = @(
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.bookSearch.simulations.BookSearchSmokeSimulation"; Name = "Book Search - Smoke Test" }
        )
    }
    { $_ -in "load", "search-load" } {
        $SimulationsToRun = @(
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.bookSearch.simulations.BookSearchLoadSimulation"; Name = "Book Search - Load Test" }
        )
    }
    { $_ -in "stress", "search-stress" } {
        $SimulationsToRun = @(
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.bookSearch.simulations.BookSearchStressSimulation"; Name = "Book Search - Stress Test" }
        )
    }
    { $_ -in "erroneous-smoke" } {
        $SimulationsToRun = @(
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookSmokeSimulation"; Name = "Erroneous Books - Smoke Test (Secured Admin)" }
        )
    }
    { $_ -in "erroneous-load" } {
        $SimulationsToRun = @(
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookLoadSimulation"; Name = "Erroneous Books - Load Test (Secured Admin)" }
        )
    }
    { $_ -in "erroneous-stress" } {
        $SimulationsToRun = @(
            [PSCustomObject]@{ Class = "org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookStressSimulation"; Name = "Erroneous Books - Stress Test (Secured Admin)" }
        )
    }
    { $_ -in "admin-smoke" } {
        $SimulationsToRun = @(
            [PSCustomObject]@{ Class = "org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateSmokeSimulation"; Name = "Admin User Update - Smoke Test (Secured Admin)" }
        )
    }
    { $_ -in "admin-load" } {
        $SimulationsToRun = @(
            [PSCustomObject]@{ Class = "org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateLoadSimulation"; Name = "Admin User Update - Load Test (Secured Admin)" }
        )
    }
    { $_ -in "admin-stress" } {
        $SimulationsToRun = @(
            [PSCustomObject]@{ Class = "org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateStressSimulation"; Name = "Admin User Update - Stress Test (Secured Admin)" }
        )
    }
    { $_ -in "5", "exit", "q" } {
        Write-Host "Exiting." -ForegroundColor DarkGray
        exit 0
    }
    default {
        Write-Error "Invalid simulation choice: $Simulation. Run with no arguments to see the interactive menu."
        exit 1
    }
}

function Test-ServerHealth {
    param([string]$Url)
    try {
        $response = Invoke-WebRequest -Uri "$Url$HealthCheckEndpoint" -Method Get -TimeoutSec 2 -UseBasicParsing -ErrorAction SilentlyContinue
        return ($response.StatusCode -eq 200)
    } catch {
        return $false
    }
}

# Verify target backend health
if (-not (Test-ServerHealth -Url $BaseUrl)) {
    Write-Host ""
    Write-Host "[ERROR] Target backend at $BaseUrl is not running or unreachable." -ForegroundColor Red
    Write-Host "Health check failed for: $BaseUrl$HealthCheckEndpoint" -ForegroundColor Yellow
    Write-Host "Please ensure your backend server is running before executing load tests (e.g. .\gradlew.bat :book-api-app:run)." -ForegroundColor Yellow
    Write-Host ""
    exit 1
}

Write-Host "Target backend is active at $BaseUrl." -ForegroundColor Green

$GatlingExitCode = 0
$TotalCount = $SimulationsToRun.Count
$Index = 1

foreach ($sim in $SimulationsToRun) {
    Write-Host ""
    Write-Host "=====================================================" -ForegroundColor Cyan
    Write-Host "[$Index/$TotalCount] Running Gatling: $($sim.Name)" -ForegroundColor Cyan
    Write-Host "Target Base URL: $BaseUrl" -ForegroundColor DarkCyan
    Write-Host "Simulation Class: $($sim.Class)" -ForegroundColor DarkCyan
    Write-Host "=====================================================" -ForegroundColor Cyan

    & .\gradlew.bat :load-tests:gatlingRun "--simulation=$($sim.Class)" "-DbaseUrl=$BaseUrl"
    $GatlingExitCode = $LASTEXITCODE

    if ($GatlingExitCode -ne 0) {
        Write-Error "Simulation '$($sim.Name)' failed or failed SLA assertions with exit code $GatlingExitCode. Aborting subsequent tests in suite."
        break
    }
    $Index++
}

exit $GatlingExitCode
