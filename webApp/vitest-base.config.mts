import { defineConfig } from 'vitest/config';

export default defineConfig({
  test: {
    // Node 25 and later have a global localStorage that warns when it is read without --localstorage-file. The tests
    // use jsdom's storage, so Node's own is switched off in the test workers.
    execArgv: ['--no-experimental-webstorage'],
  },
});
