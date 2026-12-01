# Financial Health deployment

The existing Docker image, Render service and Telegram bot serve the upgrade. Build the frontend and backend through the existing pipeline. Optional settings are `FINORA_FINANCIAL_HEALTH_SCHEDULER_ENABLED` to control scheduled calculation and `FINORA_FINANCIAL_HEALTH_MINIMUM_COHORT` to raise the admin minimum above ten. Existing database, session and Telegram configuration continues to apply.

V11 runs through Flyway on authorized startup. Verify the migration version and seeded role permissions and menus. Open the feature under a personal session, then confirm the separate aggregate page under an admin session. Scheduled work runs only while the service is awake. Pending due work resumes in bounded batches. A missed month-end observation remains missing. Telegram delivery may be delayed while the service sleeps.
