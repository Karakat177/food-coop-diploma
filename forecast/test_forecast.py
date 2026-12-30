from datetime import date

from forecast import errors, mean_model, monday, series


def test_series_fills_empty_weeks_and_skips_the_current_one():
    points = {date(2026, 11, 2): 50.0, date(2026, 11, 16): 100.0, date(2026, 11, 23): 7.0}
    assert series(points, date(2026, 11, 23)) == [50.0, 0.0, 100.0]


def test_mean_uses_the_last_four_weeks():
    assert mean_model([1000, 10, 20, 30, 40]) == 25


def test_errors():
    assert errors([10, 20]) == (None, None)
    # week 3: the model says 15, the naive forecast says 20, real demand is 15
    assert errors([10, 20, 15]) == (0, 5)


def test_monday():
    assert monday(date(2026, 12, 25)) == date(2026, 12, 21)
