# LostnFound

Campus lost-and-found system with AI matching. Solo learning project for placements. The plan is in [plan.md](plan.md).

## Record every step and decision

The owner wants a full record of how the project was built, to learn from at each phase review.

- **After each working session**, add an entry at the top of [docs/devlog.md](docs/devlog.md): did, decided, broke or stuck, learned, next.
- **When a choice would be hard or costly to change** (a tool, library, schema design, API shape, security rule, trade-off), write a decision record in `docs/decisions/` using the template in [its README](docs/decisions/README.md), and add it to the index. Include the options considered, why, limitations, what would make us revisit it, and likely interview questions.
- Never rewrite an accepted decision record. Write a new one and mark the old one "Superseded by 00NN".
- **At the end of a phase**, offer to write `docs/phase-reviews/phase-N.md` from the dev log and decision records.
- Explain the reasoning behind changes as you make them; the owner is learning the technology, not only shipping it.

## Don't

- Don't add `Co-Authored-By: Claude` (or any Claude or AI attribution) to commit messages or pull request descriptions. Commits are authored by the owner only.

- Don't use or copy code from the earlier course-project repository (`sathyanarayanan-snoed/LostnFound`). This is a new project.
- Don't commit secrets, `.env` files, database files or uploads.
