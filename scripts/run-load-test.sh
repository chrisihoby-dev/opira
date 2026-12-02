#!/usr/bin/env bash
set -eo pipefail

DEFAULT_BASE_URL="http://localhost:8083"
HEALTH_CHECK_ENDPOINT="/api.json"
SIM_CHOICE="$1"
BASE_URL="${2:-$DEFAULT_BASE_URL}"

# Interactive prompt if no simulation argument is provided and running in interactive terminal
if [ -z "$SIM_CHOICE" ]; then
  if [ -t 0 ]; then
    echo "====================================================="
    echo "               Opira Load Test Runner                "
    echo "====================================================="
    echo "Select a test suite to run:"
    echo "  [1] Book Search Suite            (Smoke -> Load -> Stress)"
    echo "  [2] Erroneous Book Search Suite  (Smoke -> Load -> Stress, JWT Admin)"
    echo "  [3] Admin User Update Suite      (Smoke -> Load -> Stress, JWT Admin)"
    echo "  [4] All Suites (Full Audit)      (Runs all test suites sequentially)"
    echo "  [5] Exit"
    echo ""
    read -r -p "Enter your choice [1-5] (default: 1): " USER_INPUT
    SIM_CHOICE="${USER_INPUT:-1}"
  else
    SIM_CHOICE="1"
  fi
fi

SIM_CLASSES=()
SIM_NAMES=()

case "$SIM_CHOICE" in
  1|search|search-suite)
    SIM_CLASSES=(
      "org.opira.loadtest.book.bookSearch.simulations.BookSearchSmokeSimulation"
      "org.opira.loadtest.book.bookSearch.simulations.BookSearchLoadSimulation"
      "org.opira.loadtest.book.bookSearch.simulations.BookSearchStressSimulation"
    )
    SIM_NAMES=(
      "Book Search - Smoke Test"
      "Book Search - Load Test"
      "Book Search - Stress Test"
    )
    ;;
  2|erroneous|erroneous-suite)
    SIM_CLASSES=(
      "org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookSmokeSimulation"
      "org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookLoadSimulation"
      "org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookStressSimulation"
    )
    SIM_NAMES=(
      "Erroneous Books - Smoke Test (Secured Admin)"
      "Erroneous Books - Load Test (Secured Admin)"
      "Erroneous Books - Stress Test (Secured Admin)"
    )
    ;;
  3|admin|admin-suite|admin-update)
    SIM_CLASSES=(
      "org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateSmokeSimulation"
      "org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateLoadSimulation"
      "org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateStressSimulation"
    )
    SIM_NAMES=(
      "Admin User Update - Smoke Test (Secured Admin)"
      "Admin User Update - Load Test (Secured Admin)"
      "Admin User Update - Stress Test (Secured Admin)"
    )
    ;;
  4|all|full)
    SIM_CLASSES=(
      "org.opira.loadtest.book.bookSearch.simulations.BookSearchSmokeSimulation"
      "org.opira.loadtest.book.bookSearch.simulations.BookSearchLoadSimulation"
      "org.opira.loadtest.book.bookSearch.simulations.BookSearchStressSimulation"
      "org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookSmokeSimulation"
      "org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookLoadSimulation"
      "org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookStressSimulation"
      "org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateSmokeSimulation"
      "org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateLoadSimulation"
      "org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateStressSimulation"
    )
    SIM_NAMES=(
      "Book Search - Smoke Test"
      "Book Search - Load Test"
      "Book Search - Stress Test"
      "Erroneous Books - Smoke Test (Secured Admin)"
      "Erroneous Books - Load Test (Secured Admin)"
      "Erroneous Books - Stress Test (Secured Admin)"
      "Admin User Update - Smoke Test (Secured Admin)"
      "Admin User Update - Load Test (Secured Admin)"
      "Admin User Update - Stress Test (Secured Admin)"
    )
    ;;
  smoke|search-smoke)
    SIM_CLASSES=("org.opira.loadtest.book.bookSearch.simulations.BookSearchSmokeSimulation")
    SIM_NAMES=("Book Search - Smoke Test")
    ;;
  load|search-load)
    SIM_CLASSES=("org.opira.loadtest.book.bookSearch.simulations.BookSearchLoadSimulation")
    SIM_NAMES=("Book Search - Load Test")
    ;;
  stress|search-stress)
    SIM_CLASSES=("org.opira.loadtest.book.bookSearch.simulations.BookSearchStressSimulation")
    SIM_NAMES=("Book Search - Stress Test")
    ;;
  erroneous-smoke)
    SIM_CLASSES=("org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookSmokeSimulation")
    SIM_NAMES=("Erroneous Books - Smoke Test (Secured Admin)")
    ;;
  erroneous-load)
    SIM_CLASSES=("org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookLoadSimulation")
    SIM_NAMES=("Erroneous Books - Load Test (Secured Admin)")
    ;;
  erroneous-stress)
    SIM_CLASSES=("org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookStressSimulation")
    SIM_NAMES=("Erroneous Books - Stress Test (Secured Admin)")
    ;;
  admin-smoke)
    SIM_CLASSES=("org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateSmokeSimulation")
    SIM_NAMES=("Admin User Update - Smoke Test (Secured Admin)")
    ;;
  admin-load)
    SIM_CLASSES=("org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateLoadSimulation")
    SIM_NAMES=("Admin User Update - Load Test (Secured Admin)")
    ;;
  admin-stress)
    SIM_CLASSES=("org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateStressSimulation")
    SIM_NAMES=("Admin User Update - Stress Test (Secured Admin)")
    ;;
  5|exit|Exit|q|Q)
    echo "Exiting."
    exit 0
    ;;
  *)
    echo "Invalid option: $SIM_CHOICE. Run without arguments to view the interactive menu."
    exit 1
    ;;
esac

# Verify target backend health
if ! curl -s -f -o /dev/null "$BASE_URL$HEALTH_CHECK_ENDPOINT"; then
  echo ""
  echo "[ERROR] Target backend at $BASE_URL is not running or unreachable."
  echo "Health check failed for: $BASE_URL$HEALTH_CHECK_ENDPOINT"
  echo "Please ensure your backend server is running before executing load tests (e.g. ./gradlew :book-api-app:run)."
  echo ""
  exit 1
fi

echo "Target backend is active at $BASE_URL."

TOTAL_COUNT=${#SIM_CLASSES[@]}
for (( i=0; i<TOTAL_COUNT; i++ )); do
  INDEX=$((i+1))
  SIM_CLASS="${SIM_CLASSES[$i]}"
  SIM_NAME="${SIM_NAMES[$i]}"

  echo ""
  echo "====================================================="
  echo "[$INDEX/$TOTAL_COUNT] Running Gatling: $SIM_NAME"
  echo "Target Base URL: $BASE_URL"
  echo "Simulation Class: $SIM_CLASS"
  echo "====================================================="

  ./gradlew :load-tests:gatlingRun --simulation="$SIM_CLASS" -DbaseUrl="$BASE_URL"
done
