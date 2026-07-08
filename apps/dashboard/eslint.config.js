import js from "@eslint/js";
import globals from "globals";
import reactHooks from "eslint-plugin-react-hooks";
import reactRefresh from "eslint-plugin-react-refresh";
import tseslint from "typescript-eslint";

export default tseslint.config(
  { ignores: ["dist", "coverage"] },
  {
    extends: [js.configs.recommended, ...tseslint.configs.recommendedTypeChecked],
    files: ["**/*.{ts,tsx}"],
    languageOptions: {
      ecmaVersion: 2020,
      globals: globals.browser,
      parserOptions: { projectService: true, tsconfigRootDir: import.meta.dirname },
    },
    plugins: {
      "react-hooks": reactHooks,
      "react-refresh": reactRefresh,
    },
    rules: {
      ...reactHooks.configs.recommended.rules,
      // The generated UI primitives intentionally colocate component helpers
      // and hooks; Vite still reloads these modules correctly.
      "react-refresh/only-export-components": "off",
      // React ignores what an event handler returns. The handlers catch their own errors.
      "@typescript-eslint/no-misused-promises": ["error", { checksVoidReturn: { attributes: false } }],
      // Pages load their data when they open, which this rule reports
      "react-hooks/set-state-in-effect": "off",
    },
  },
  {
    // Fills in browser methods on prototypes, never calls them unbound
    files: ["src/test/setup.ts"],
    rules: { "@typescript-eslint/unbound-method": "off" },
  },
);
