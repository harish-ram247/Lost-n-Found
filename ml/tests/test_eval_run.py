from contextlib import contextmanager

from eval import dataset, run
from eval.methods import category_time, random_order


@contextmanager
def oracle(s):
    found = [f.id for f in s.found]
    yield lambda lost: [lost.match] + [i for i in found if i != lost.match]


def test_a_method_that_always_ranks_the_truth_first_scores_one():
    s = dataset.load()
    result = run.evaluate("oracle", oracle, s, "dev")
    assert result.queries == len(s.queries("dev"))
    assert result.recall[1] == 1.0 and result.mrr == 1.0
    assert result.misses == ()


def test_reference_methods_are_deterministic_and_in_the_expected_order():
    s = dataset.load()
    rand = run.evaluate("random", random_order, s, "dev")
    rules = run.evaluate("category_time", category_time, s, "dev")
    again = run.evaluate("random", random_order, s, "dev")
    assert (again.recall, again.mrr) == (rand.recall, rand.mrr)  # seeded: same "random" score every run
    assert rules.mrr > rand.mrr


def test_misses_name_the_lost_report_and_what_came_first():
    s = dataset.load()
    rules = run.evaluate("category_time", category_time, s, "dev")
    assert len(rules.misses) == sum(1 for q in s.queries("dev")) - round(rules.recall[1] * rules.queries)
    report = run.misses_report([rules], s)
    assert f"{len(rules.misses)} of {rules.queries} not ranked first" in report
    first = rules.misses[0]
    assert first.lost in report


def test_the_test_split_needs_final(capsys):
    assert run.main(["--split", "test"]) == 2
    assert "held back" in capsys.readouterr().err
    assert run.main(["--split", "test", "--final", "-m", "random"]) == 0
