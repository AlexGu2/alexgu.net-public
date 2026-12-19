import path from "node:path";
import { MINIMUM_PASSWORD_LENGTH, PasswordStore } from "./auth.ts";

/** Reads a line from the terminal without showing what is typed. */
function askHidden(question: string): Promise<string> {
  return new Promise((resolve, reject) => {
    if (!process.stdin.isTTY) {
      reject(new Error("Run this in a terminal window so the password can be typed privately."));
      return;
    }
    process.stdout.write(question);
    let typed = "";
    process.stdin.setRawMode(true);
    process.stdin.resume();
    process.stdin.setEncoding("utf8");

    const finish = (): void => {
      process.stdin.off("data", onData);
      process.stdin.setRawMode(false);
      process.stdin.pause();
      process.stdout.write("\n");
    };
    const onData = (chunk: string): void => {
      for (const character of chunk) {
        if (character === "\r" || character === "\n") {
          finish();
          resolve(typed);
          return;
        }
        if (character === "\u0003") {
          finish();
          reject(new Error("Cancelled. No password was changed."));
          return;
        }
        if (character === "\u007f" || character === "\b") typed = typed.slice(0, -1);
        else typed += character;
      }
    };
    process.stdin.on("data", onData);
  });
}

async function main(): Promise<void> {
  const dataDirectory = path.resolve(process.env.ALEX_PHOTOS_DATA ?? "data");
  const store = new PasswordStore(path.join(dataDirectory, "auth.json"));
  console.log(
    store.isSet() ? "This will replace the current password." : "This sets the password for your server.",
  );
  console.log(`Use at least ${MINIMUM_PASSWORD_LENGTH} characters. Nothing is shown while you type.\n`);

  const password = await askHidden("New password: ");
  if (password.length < MINIMUM_PASSWORD_LENGTH) {
    throw new Error(`That is too short. Use at least ${MINIMUM_PASSWORD_LENGTH} characters.`);
  }
  const again = await askHidden("Type it again: ");
  if (again !== password) throw new Error("The two passwords did not match. Nothing was changed.");

  await store.set(password);
  console.log("\nPassword saved. The running server uses it straight away; no restart is needed.");
  console.log(
    "Phones that were already logged in stay logged in. Each phone logs in once with this password.",
  );
}

main().catch((error: unknown) => {
  console.error(error instanceof Error ? error.message : error);
  process.exit(1);
});
