"""Baseline demand forecast for next week, by product and district (FR-30, AD-8).

Model: mean of the last four complete weeks. It is compared with the naive forecast
"next week = last week" by the mean absolute error (MAE) on past weeks.
Run weekly:  DATABASE_URL=postgresql://user:password@host/db python forecast.py
"""
import os
from datetime import date, timedelta

WINDOW = 4
MIN_WEEKS = 2  # with less history there is nothing to forecast from

QUERY = """
    SELECT i.product_id, o.district_id, max(i.name_kk), max(i.name_ru),
           date_trunc('week', o.created_at AT TIME ZONE 'Asia/Almaty')::date AS week, sum(i.qty)::float
    FROM orders.supplier_order o JOIN orders.order_item i ON i.order_id = o.id
    GROUP BY 1, 2, 5
"""


def monday(day: date) -> date:
    return day - timedelta(days=day.weekday())


def series(points: dict, this_week: date) -> list:
    """Weekly quantities from the first order to the last complete week; weeks without orders are zeros."""
    week, values = min(points), []
    while week < this_week:
        values.append(points.get(week, 0.0))
        week += timedelta(weeks=1)
    return values


def mean_model(history: list) -> float:
    last = history[-WINDOW:]
    return sum(last) / len(last)


def errors(values: list):
    """MAE of the model and of the naive forecast; each week is predicted only from the weeks before it."""
    pairs = [(mean_model(values[:i]), values[i - 1], values[i]) for i in range(MIN_WEEKS, len(values))]
    if not pairs:
        return None, None
    return (sum(abs(m - real) for m, _, real in pairs) / len(pairs),
            sum(abs(n - real) for _, n, real in pairs) / len(pairs))


def main() -> None:
    import psycopg
    today = date.today()
    this_week, next_week = monday(today), monday(today) + timedelta(weeks=1)
    with psycopg.connect(os.environ["DATABASE_URL"]) as db:
        groups = {}
        for product, district, kk, ru, week, qty in db.execute(QUERY):
            groups.setdefault((product, district), (kk, ru, {}))[2][week] = qty
        written = 0
        for (product, district), (kk, ru, points) in groups.items():
            values = series(points, this_week)
            if len(values) < MIN_WEEKS:
                continue
            model_mae, naive_mae = errors(values)
            db.execute("""
                INSERT INTO analytics.demand_forecast (product_id, district_id, week, name_kk, name_ru, qty, model, model_mae, naive_mae)
                VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s)
                ON CONFLICT (product_id, district_id, week) DO UPDATE SET qty = excluded.qty, model = excluded.model,
                    model_mae = excluded.model_mae, naive_mae = excluded.naive_mae, created_at = now()""",
                       (product, district, next_week, kk, ru, round(mean_model(values), 3), f"mean-{WINDOW}-weeks", model_mae, naive_mae))
            written += 1
    print(f"Forecast for the week of {next_week}: {written} rows")


if __name__ == "__main__":
    main()
