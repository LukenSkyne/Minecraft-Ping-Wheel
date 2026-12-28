# Contributing to Ping For It

Thank you for your interest in contributing to **Ping For It**!  

To ensure a smooth process, please follow these guidelines.

---

## 🌳 Branches and Versions

### **Default Branch (1.21.1)**
- This is the **primary development branch** and the only one where new features / fixes are built.
- All pull requests (PRs) target this branch unless explicitly stated otherwise.

### **Version Branches**
- PRs for porting / migrating mod to other versions are allowed.
  - Recommand start porting based on a specific version tag of 1.21.1 branch.
  - Porting should be done under the constraints of the documentation, unless the implementation of a certain version of the game makes the documentation constraints difficult to implement.

---

## 🤖 AI Guidelines & Resources

### Pull Requests (PRs)

We're happy with how AI encourages more people to contribute to the modding community. To keep our review process manageable for maintainers and ensure high quality, we kindly ask you follow these guidelines when using AI:

- **No purely AI-generated PRs.** You are welcome to use AI to assist with coding, as long as you:
  - Understand the architecture and code related to your changes. 
  - **(Required)** Write your PR description in your own words. (Using AI for translation is totally fine!)
  - **(Required)** Be transparent about AI usage. If you used AI, please briefly mention where and how in your PR description, or have visible AI users in the commit history.
- **Keep AI-assisted PRs ready for review.** Before submitting, please make sure you:
  - Compile and test your changes yourself to confirm everything works as expected.
  - Explain why the PR is needed (for example, by linking to an existing issue or briefly describing the problem it solves).

PRs that don't follow these guidelines may be closed without review. Repeatedly ignoring the **(Required)** rules may result in a temporary or permanent restriction from opening new PRs.

> **Short on time or energy?** If you don't have the bandwidth to dive into the codebase right now, that's completely okay! Feel free to **open a new issue** or **comment on an already opened one** with your idea, bug report, or feedback. Even without writing code, your input is valuable and always appreciated!

### Documentation & AI Assistants

We've included an `AGENTS.md` file in the documentation folder with instructions to help both you and your AI tools understand the mod's codebase and update the docs. 

It also outlines our preferred documentation style & workflow for AI agents. Please make sure your tool follow those guidelines when making changes to the documentation.

---

## ☕ Java Style

- Annotate every class declared in a newly added source file with JetBrains `@NotNullByDefault`.
- Annotate any type, field, parameter, return value, local variable, or generic type argument that may be `null` with `@Nullable`. Do not leave nullability implicit in code you touch.
- Annotate immutable arrays and collections with `@Unmodifiable` or `@UnmodifiableView`, as appropriate. For arrays, use type-use syntax such as `String @Unmodifiable []`.

---

## 📝 Documentation

- Before editing anything under `docs/`, read the [documentation guide](https://github.com/a-Void-Deer/Minecraft-Ping-For-It/blob/1.21.1/docs/README.md) and use it to find the page that owns the fact you are changing. It explains document authority and routes each kind of change to the owning pages.

---

## 🚀 Pull Requests
- PRs, if merged, are **usually squashed** into a single commit.

---

Thanks for contributing! ✨

> This contribution guide is rewritten based on [LukenSkyne's contributing guideline](https://github.com/LukenSkyne/Minecraft-Ping-Wheel/blob/1.18.2/CONTRIBUTING.md).