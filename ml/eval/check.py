"""Checks the test set and prints what's in it. Run after every edit:

    python -m eval.check
"""

from __future__ import annotations

import sys
from collections import Counter

from eval import dataset


def main() -> int:
    try:
        s = dataset.load()
    except dataset.InvalidSet as e:
        print(f"The test set has problems:\n{e}", file=sys.stderr)
        return 1
    for key, value in dataset.summary(s).items():
        print(f"{key:>17}: {value}")
    pairs = [q for q in s.lost if q.match is not None]
    by_category = Counter(q.category for q in pairs)
    print("\nPairs by the owner's category:")
    for category, n in by_category.most_common():
        print(f"{category:>17}: {n}")
    found_by_id = {f.id: f for f in s.found}
    disagree = sum(found_by_id[q.match].category != q.category for q in pairs)
    print(f"\nPairs where owner and finder chose different categories: {disagree}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
