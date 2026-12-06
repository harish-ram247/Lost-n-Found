"""The alert cut-off (decision 0029), and the backend running the numbers tuned here."""

from pathlib import Path

import numpy as np
import yaml

from eval.dataset import TIME_SLACK
from eval.hybrid import CHOSEN, Features, Weights
from eval.threshold import ALERT_THRESHOLD, Point, choose, curve, main

TEXT_ONLY = Weights(0, 0, 0, 24)


def _f(lost, match, scores):
    ids = [f"F{i}" for i in range(len(scores))]
    zeros = np.zeros(len(scores))
    return Features(lost, match, ids, np.array(scores, dtype=float), zeros, zeros, zeros)


def test_counts_every_pair_above_the_cut_off_and_who_got_a_wrong_alert():
    fs = [
        _f("A", "F0", [0.95, 0.90, 0.50]),  # true match alerted, plus one wrong alert
        _f("B", "F1", [0.60, 0.70, 0.10]),  # true match below the cut-off
        _f("N", None, [0.88, 0.20, 0.10]),  # never found: any alert is wrong
    ]
    [p] = curve(fs, TEXT_ONLY, np.array([0.85]))
    assert (p.alerts, p.correct, p.pairs) == (3, 1, 2)
    assert (p.never_found_alerted, p.owners_with_wrong_alert) == (1, 2)
    assert p.precision == 1 / 3 and p.recall == 0.5


def test_chooses_the_lowest_cut_off_that_keeps_precision_at_the_target_from_there_up():
    pts = [Point(0.7, 10, 6, 10, 0, 0), Point(0.8, 8, 6, 10, 0, 0), Point(0.9, 4, 2, 10, 0, 0), Point(1.0, 2, 2, 10, 0, 0)]
    # 0.8 reaches 75%, but 0.9 dips to 50%: precision must hold all the way up, so 1.0
    assert choose(pts, 0.7).threshold == 1.0


def test_the_backend_runs_the_weights_and_cut_off_chosen_here():
    yml = Path(__file__).resolve().parents[2] / "backend" / "src" / "main" / "resources" / "application.yml"
    matching = yaml.safe_load(yml.read_text(encoding="utf-8"))["app"]["matching"]
    assert matching["place-weight"] == CHOSEN.place
    assert matching["time-weight"] == CHOSEN.time
    assert matching["time-scale"] == f"PT{CHOSEN.tau_hours:g}H"
    # The time rule decides which items are candidates at all, in the eval and in the app.
    assert matching["time-slack"] == f"PT{TIME_SLACK.total_seconds() / 3600:g}H"
    assert CHOSEN.category == 0  # the backend has no category bonus at all
    assert matching["alert-threshold"] == ALERT_THRESHOLD


def test_the_test_split_needs_final(capsys):
    assert main(["--split", "test"]) == 2
    assert "held back" in capsys.readouterr().err
