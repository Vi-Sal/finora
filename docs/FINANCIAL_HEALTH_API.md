# Financial Health API

Under `/api/v1/financial-health`, owner-authorized GET routes expose overview, score, breakdown, history, recommendations, settings, profile, emergency-fund, milestones and reports. History accepts DAILY or MONTHLY and a limit of 1–366. Reports use `/reports/{YYYY-MM}` and `/reports/{YYYY-MM}/pdf`. Save configuration via PATCH settings or profile. POST supports simulate, recalculate, reviews and recommendations/{code}/dismiss.

An assessment includes `result` with level, score status, coverage, confidence and six components, plus `observation` with the dates, currency, FX and metric inputs. `version` and `calculatedAt` describe the policy and observed time. The simulator accepts signed decimal strings for monthly income, expense, emergency and debt changes, optional changes to monthly essential expenses and planned emergency contributions, and a nonnegative one-time purchase in the assessment currency.

Admin routes under `/api/v1/admin/financial-health` expose overview, trends, distribution and adoption. There are no individual user identifiers in the aggregate responses. See [RBAC architecture](RBAC_ARCHITECTURE.md).
