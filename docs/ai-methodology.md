# Experimental AI methodology

The offline demand experiment targets one-week-ahead gross requested units by city, blood group and component. The generator creates synthetic series. Preprocessing validates provenance, dates, coverage, values and cutoff eligibility. Feature generation skips targets or histories with missing or ineligible values.

Features use calendar fields, lags of 1, 2, 4, 8, 12 and 52 weeks, rolling means over 4 and 12 weeks, four-week standard deviation and a four-week trend. Lags and rolling windows use prior observed weeks. Chronological train, validation and test splits support a rolling one-step protocol.

Training fits one-hot encoding for categories and numeric scaling on the training split. Candidates are linear regression, random forest and gradient boosting. Baselines use the previous week, the corresponding week a year earlier and a four-week moving average. Validation mean absolute error selects the candidate or baseline. Predictions are clipped at zero. Reports include MAE, RMSE, WAPE when defined and signed bias.

The holdout evaluator checks the synthetic data and report contract and refits candidates in memory on training data. It preserves the validation selection, compares holdout performance with baselines, reports subgroup metrics and checks validation-to-test degradation. Local artifacts and evaluation reports stay outside Git.

The FastAPI demonstration runs fixture-based rules for shortage, inventory and donor prioritization under `/api/v1`. Fixture readiness is separate from model readiness. Model activation remains disabled and the donor-response prediction endpoint returns `MODEL_NOT_READY` after valid authentication and request validation. Assessments use synthetic data and recommendations are advisory. Real-world clinical validation remains future work.
