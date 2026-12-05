from eval import dataset, run
from eval.methods import category_time, random_order


def test_a_method_that_always_ranks_the_truth_first_scores_one():
    s = dataset.load()
    oracle = lambda lost, found: [lost.match] + [f.id for f in found if f.id != lost.match]
    result = run.evaluate("oracle", oracle, s, "dev")
    assert result.queries == len(s.queries("dev"))
    assert result.recall[1] == 1.0 and result.mrr == 1.0


def test_reference_methods_are_deterministic_and_in_the_expected_order():
    s = dataset.load()
    rand = run.evaluate("random", random_order, s, "dev")
    rules = run.evaluate("category_time", category_time, s, "dev")
    again = run.evaluate("random", random_order, s, "dev")
    assert (again.recall, again.mrr) == (rand.recall, rand.mrr)  # seeded: same "random" score every run
    assert rules.mrr > rand.mrr


def test_the_test_split_needs_final(capsys):
    assert run.main(["--split", "test"]) == 2
    assert "held back" in capsys.readouterr().err
    assert run.main(["--split", "test", "--final", "-m", "random"]) == 0
