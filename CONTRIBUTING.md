# Contributing

Thank you for helping. This is a fork for the Retroid Pocket Nova: what would help every device is best sent to
[the original project](https://github.com/si-klyde/nostalre-launcher) first.

1. Set up with [docs/development.md](docs/development.md). `make help` lists every command.
2. Branch from `nova`. Changes to the game go to the
   [client fork](https://github.com/mvgiacomello/nostalre-retroid-pocket-nova), changes to the servers to the
   [server fork](https://github.com/mvgiacomello/rathena-nostalre-retroid-pocket-nova):
   [how](docs/development.md#changing-the-game-or-the-servers).
3. Add a test that fails without your change ([docs/testing.md](docs/testing.md)).
4. Run `make ci`.
5. Open a pull request that says what changed, why, and how you tried it: on which device, or that you had none.

One change per commit, with a subject such as `scripts: find the Nova by its model` and the reason in the body. Match the
style of the file; [CLAUDE.md](CLAUDE.md) has the few rules that hold everywhere. AI tools are welcome, and you answer for
what they wrote.

Everyone here follows the [code of conduct](CODE_OF_CONDUCT.md).

**Never** commit or attach game files or anything extracted from them, signing keys, or a save: [why](docs/legal.md).
