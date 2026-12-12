# CoinSense Guardian

CoinSense Guardian is an offline personal finance management application for Windows, built with Java 21, JavaFX 21 and SQLite.

The application helps users track income and expenses, manage budgets, monitor savings, calculate estimated taxes and plan for financial emergencies through a centralised desktop interface.

## Quick Start — Windows

CoinSense Guardian is a standalone desktop application. No installer, separate Java installation or IDE is required to run the packaged version.

1. Download and extract the complete packaged application.
2. Navigate to the following directory:

   `dist/CoinSense Guardian/`

3. Double-click `CoinSense Guardian.exe` to launch the application.
4. Optionally, create a desktop shortcut for easier access.

**Important:** Keep the executable and its accompanying application and runtime folders together. Do not move the executable independently.

All financial records and preferences are stored locally.

## Features

| Feature | Description |
| --- | --- |
| Financial Overview | View monthly income, expenses, commitments, savings and financial health. |
| Transactions | Record, edit, categorise and track financial transactions. |
| Recurring Transactions | Manage recurring income, allowances and scheduled payments. |
| Commitments | Monitor financial obligations and payment status. |
| Budget Management | Allocate monthly income and monitor spending across categories. |
| Savings Goals | Create savings targets and track contributions and withdrawals. |
| Tax Estimation | Estimate Malaysian personal income tax using supported assessment-year configurations. |
| Crisis Simulation | Evaluate financial resilience during unexpected financial emergencies. |
| Loan Calculator | Estimate loan repayments, repayment schedules and affordability. |
| Financial Reports | Generate and export financial reports in PDF, Excel and CSV formats. |
| Appearance | Switch between light and dark themes. |
| Data Management | Manage local financial records, backups, restoration and legacy data migration. |

## Technologies Used

- Java 21
- JavaFX 21
- SQLite
- Xerial SQLite JDBC
- Apache Maven
- Apache PDFBox
- FastExcel
- JUnit 5
- CSS
- SVG
- Java jpackage

## Application Design

CoinSense Guardian uses a native JavaFX interface with reusable UI components and a consistent visual design across all pages.

The application supports:

- Light and dark themes
- Colour-coded financial summary cards
- Responsive desktop layouts
- Reusable forms, tables, dialogs and charts
- Inline input validation
- User-friendly notifications
- Confirmation dialogs for destructive actions
- Persistent user preferences
- Dashboard privacy controls

Users can change the application theme through Settings or the theme button in the toolbar. The selected theme is automatically restored when the application is reopened.

Original SVG branding assets and desktop renderings are located in `src/main/resources/branding`.

## Reliability and Exception Handling

The application is designed to handle unexpected errors while maintaining financial data integrity.

Reliability features include:

- Input validation and financial boundary checks
- User-friendly error messages
- Immediate persistence of completed financial changes
- Database transaction management
- Protection against conflicting application instances
- Unsaved changes confirmation
- Automatic and manual database backups
- Validated database restoration
- Rotating diagnostic logs
- Safe database migration
- Background processing for longer operations

CoinSense allows one running instance per data directory. A second launch requests focus for the existing application window.

Forms retain user inputs when validation fails and request confirmation before discarding unsaved changes.

Diagnostic logs record timestamps, exception types and code locations without including financial values.

## Data Storage and Privacy

CoinSense Guardian operates offline and stores financial information locally.

The default database location is:

`%LOCALAPPDATA%\CoinSense Guardian\guardian.sqlite`

The application automatically creates the required data directory and database during its first launch.

Financial data is stored separately from the packaged application, allowing the executable to be rebuilt or replaced without intentionally removing existing records.

A separate data directory can be configured using the `COINSENSE_DATA_DIR` environment variable for development and testing.

The Overview page provides a **Hide amounts** option that hides financial figures, charts and ledger previews.

**Privacy limitation:** The SQLite database and its backups are stored locally without application-level encryption.

## Backup and Recovery

Database management is available through Settings.

Supported operations include:

- Automatic daily backups
- Manual database backups
- Validated database restoration
- Financial report exports
- Monthly financial closing
- Application data reset
- Legacy data migration

Automatic backup preferences can be configured through:

**Settings → Data Management → Backup preferences**

By default, the application retains 14 daily backups. Manual backups, migration backups, restore-safety copies and reset-safety copies are retained separately.

Restore and reset operations require confirmation and create a safety copy before replacing existing data.

If an established database cannot be read, the application preserves the original database and offers restoration from a validated backup.

Database status, storage location, last backup and diagnostic logs are available under **Settings → About**.

## Financial Calculations

### Transaction Ledger

Financial amounts are stored as integer sen to maintain monetary precision.

Scheduled commitments are included in financial obligations according to their due dates and become expenses when marked as paid.

The same commitment record supplies both views to prevent double counting.

Savings contributions transfer cash into savings goals, while withdrawals transfer funds back into available cash.

Opening savings are tracked separately.

Cash and savings balances are calculated through the selected month end. Future-dated recurring records are included in their corresponding financial periods.

### Budget Management

Budget allocation is based on monthly income after configured estimated tax.

The default allocation follows the 50/30/20 budgeting rule and can be customised.

The budgeting system supports:

- Custom budget allocations
- Category-based spending
- Paid commitment integration
- Category rollover
- Monthly financial closing
- Historical transaction preservation

Residual sen are distributed according to the largest fractional allocation shares.

Monthly closing retains the default split for the closed month and prepares the following month without deleting transaction history.

### Tax Estimation

The tax estimator uses assessment-year configurations instead of hardcoded default maximum claims.

Calculations include:

- Eligible tax relief claims entered by the user
- Progressive marginal tax brackets
- Eligible personal rebates
- Eligible zakat rebates

The current configuration supports Malaysian resident assessment years 2023–2025 and a subset of relief categories.

Other assessment years and relief categories outside the existing configuration require verification.

The tax estimator is intended for financial planning and does not replace an official tax assessment.

Official references:

- [HASiL — Income Tax Rates](https://www.hasil.gov.my/en/individu/kadar-cukai/)
- [HASiL — Tax Reliefs](https://www.hasil.gov.my/en/individu/pelepasan-cukai/)
- [HASiL — Resident Individual Tax Computation and Rebates](https://www.hasil.gov.my/media/ld2lnn23/pr-3-2023-taxation-of-a-resident-individual-part-iii-computation-of-income-tax-and-tax-payable.pdf)

### Financial Health

The financial health score evaluates three main factors:

| Factor | Maximum Score |
| --- | --- |
| Cash surplus relative to a 20% target | 40 |
| Essential-expense savings buffer relative to a three-month target | 35 |
| Scheduled commitments relative to gross income | 25 |
| Total | 100 |

The application provides recommendations based on the calculated score and displays the underlying thresholds in its rules panel.

### Crisis Simulation

The crisis simulator evaluates financial resilience using editable financial assumptions.

Calculations include:

- Financial runway after an unexpected expense
- Estimated recovery duration
- Monthly financial deficit
- Emergency savings requirements

Financial runway is calculated using post-shock savings divided by the monthly deficit.

Recovery duration is calculated using the one-time financial shock divided by the normal monthly surplus.

The default emergency savings target is three months of essential expenses.

### Loan Affordability

The loan calculator supports flat-rate and reducing-balance repayment calculations.

Flat-rate interest is calculated using the opening principal.

Reducing-balance interest is calculated using the outstanding principal for each repayment period.

The final repayment absorbs rounding differences.

Loan affordability considers existing scheduled commitments and the proposed loan repayment against a configurable proportion of estimated net income.

The calculator is intended for financial planning. Actual loan approval depends on the lender's eligibility requirements and financing terms.

## Legacy Data Migration

Users migrating from the original CoinSense application can import their existing `.coinsense_state.ser` file.

To import legacy data:

1. Open CoinSense Guardian.
2. Select the intended financial month.
3. Navigate to **Settings → Import legacy .ser**.
4. Select the original legacy data file.

The target transaction ledger must be empty before importing.

The importer uses a bounded deserialization allowlist, validates monetary values and performs the import atomically.

Legacy data is migrated as follows:

- Recurring salary and allowance become scheduled income.
- Fixed commitments become recurring schedules.
- Resettable non-fixed commitments become dated records.
- Budget spending becomes dated transaction records.
- Opening savings become an opening contribution.
- Previous monthly reports appear under Imported history.

Tax claims must be entered again using the new assessment-year configuration.

The original legacy file is preserved after migration.

## Project Structure

| Path | Responsibility |
| --- | --- |
| `src/main/java` | JavaFX launcher, UI components, controllers, financial calculations and data services |
| `src/main/resources/guardian.css` | Shared light and dark themes and component styling |
| `src/main/resources/schema.sql` | Versioned SQLite database schema |
| `src/main/resources/tax.properties` | Offline tax rates, limits and rebates |
| `src/main/resources/icons` | Application icon assets |
| `src/main/resources/branding` | Application branding and SVG assets |
| `src/test/java` | JUnit 5 tests and optional JavaFX smoke tests |
| `.vscode` | VS Code tasks and recommended extensions |
| `scripts/package-windows.ps1` | Windows application packaging |
| `run-dev.bat` | Development application launcher |
| `build-app.bat` | Standalone application build script |
| `create-shortcut.bat` | Desktop shortcut creation script |
| `pom.xml` | Maven dependencies and build configuration |

Programmatic JavaFX views share reusable layout, form, table, dialog and chart components.

Xerial SQLite JDBC provides local database persistence.

Apache PDFBox generates paginated PDF reports, FastExcel generates Excel spreadsheets, and Java I/O handles CSV exports.

Backup, restore, legacy import and file export operations run through background tasks.

## Developer Setup

### Prerequisites

- Windows
- x64 JDK 21
- Apache Maven
- Visual Studio Code (optional)
- Extension Pack for Java (recommended for VS Code)

### Environment Configuration

1. Install JDK 21 and Apache Maven.
2. Configure `JAVA_HOME` to point to the JDK 21 directory.
3. Add the Java and Maven `bin` directories to the system PATH.
4. Verify the environment using:

```powershell
java -version
mvn -v
```

Ensure Maven reports Java 21.

### Run from Source

Open the project folder in VS Code and allow Maven to import the project dependencies.

Run the following command from the integrated terminal:

```powershell
mvn clean javafx:run
```

Alternatively, use:

**Tasks: Run Task → CoinSense: Run**

Or double-click:

`run-dev.bat`

The first Maven build may require an internet connection to download dependencies.

Once dependencies are cached, the application can be launched using Maven's offline mode:

```powershell
mvn -o clean javafx:run
```

The application itself uses local files at runtime.

## Build the Standalone Application

CoinSense Guardian uses Java jpackage to generate a standalone Windows application image.

The packaged application includes its required Java runtime and does not require an installation wizard.

To rebuild the application:

1. Close any running CoinSense Guardian application.
2. Ensure Maven and a full Windows JDK 21 are available.
3. Double-click `build-app.bat`.
4. Wait for the packaging process to complete.

The configured standard output location is:

`dist/CoinSense Guardian/`

The packaging script retains the previous application image in a `.previous-*` directory under `dist` for rollback.

To create or update a desktop shortcut, double-click:

`create-shortcut.bat`

Keep the entire generated application directory together when moving or distributing the application.

## Software Testing

The project uses JUnit 5 for automated testing.

Run the standard test suite:

```powershell
mvn test
```

Run the optional JavaFX UI smoke tests:

```powershell
mvn test '-Dcoinsense.uiTest=true'
```

The JavaFX UI test suite requires an interactive desktop session.

Tests use temporary financial ledgers to avoid modifying actual user financial records.

## Performance

The application is designed to remain lightweight and responsive during everyday financial management.

Performance considerations include:

- Local SQLite database persistence
- Reusable JavaFX components
- Virtualised transaction table rendering
- Cached transaction ranges for filtering
- Background processing for long-running operations
- Rotating diagnostic logs

Ordinary page reads and small form writes run synchronously.

Long date-range reports, file operations, startup tasks and daily backups run in the background.

## Platform Support

- Operating system: Windows
- Application type: Native desktop application
- Runtime: Java 21 and JavaFX 21
- Database: SQLite
- Internet connection: Not required for normal application use
- Installation: Not required for the packaged application

## Project Objective

CoinSense Guardian aims to provide a practical, accessible and reliable personal finance management experience while demonstrating software engineering principles, financial calculation logic, database management, exception handling, software testing and desktop application deployment.
