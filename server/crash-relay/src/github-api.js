// The GitHub REST calls the relay makes (#248, #278): issues and comments only. Crash dumps never go
// to GitHub (#257: they are kept in R2). [fetch] is injected, so tests need no network.

const API = 'https://api.github.com';
/** GitHub refuses requests without a User-Agent. */
const USER_AGENT = 'typegrain-crash-relay';

/**
 * A GitHub client with [token] (the Worker secret GITHUB_TOKEN). Each call throws when GitHub
 * answers with an error; the message names the call and the status, never the token.
 * @param {{fetch: typeof fetch, token: string}} options
 */
export function githubClient({ fetch, token }) {
  async function call(method, path, body) {
    const response = await fetch(`${API}${path}`, {
      method,
      headers: {
        authorization: `Bearer ${token}`,
        accept: 'application/vnd.github+json',
        'x-github-api-version': '2022-11-28',
        'content-type': 'application/json',
        'user-agent': USER_AGENT,
      },
      body: JSON.stringify(body),
    });
    if (!response.ok) throw new Error(`GitHub ${method} ${path} answered ${response.status}`);
    return response.json();
  }
  return {
    /** Opens an issue in [repo] ("owner/name"); returns its number. */
    async createIssue(repo, { title, body, labels }) {
      const issue = await call('POST', `/repos/${repo}/issues`, { title, body, labels });
      return issue.number;
    },
    /**
     * One [page] (from 1) of up to [perPage] issues of [repo], open and closed, updated at or after
     * [since] (ISO time), newest first: number and body each.
     */
    async listIssues(repo, { since, page, perPage }) {
      const query = new URLSearchParams({ state: 'all', since, sort: 'created', direction: 'desc', per_page: String(perPage), page: String(page) });
      const issues = await call('GET', `/repos/${repo}/issues?${query}`);
      return issues.map((issue) => ({ number: issue.number, body: issue.body ?? '' }));
    },
    /** Comments on issue [number] in [repo]. */
    async addComment(repo, number, body) {
      await call('POST', `/repos/${repo}/issues/${number}/comments`, { body });
    },
  };
}
