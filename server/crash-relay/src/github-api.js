// The GitHub REST calls the relay makes (#248, #278): issues and comments only. Crash dumps never go
// to GitHub (#257: they are kept in R2). [fetch] is injected, so tests need no network.

const API = 'https://api.github.com';
/** GitHub refuses requests without a User-Agent. */
const USER_AGENT = 'typegrain-crash-relay';

/**
 * [fetch] that makes at most [limit] requests and then throws: a Worker's invocation may make only so
 * many subrequests (50 on the Workers Free plan), and a job that is given its share cannot take another's.
 */
export function limitedFetch(fetch, limit) {
  let left = limit;
  return (...args) => {
    if (left <= 0) return Promise.reject(new Error(`the budget of ${limit} GitHub calls for this job is used up`));
    left--;
    return fetch(...args);
  };
}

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
    // The query is left out: a look-up by time or label has no business in a log line.
    if (!response.ok) throw new Error(`GitHub ${method} ${path.split('?')[0]} answered ${response.status}`);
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
     * [since] (ISO time), oldest first by creation: number, creation time and body each.
     */
    async listIssues(repo, { since, page, perPage }) {
      const query = new URLSearchParams({ state: 'all', since, sort: 'created', direction: 'asc', per_page: String(perPage), page: String(page) });
      const issues = await call('GET', `/repos/${repo}/issues?${query}`);
      return issues.map((issue) => ({ number: issue.number, createdAt: issue.created_at, body: issue.body ?? '' }));
    },
    /**
     * One [page] of the issues of [repo] that carry [label], open and closed, oldest first (so a page
     * does not move while the old ones are read): number, GraphQL id, creation time, body, and whether
     * it is a pull request.
     */
    async listLabelled(repo, { label, page, perPage, state = 'all' }) {
      const query = new URLSearchParams({ labels: label, state, sort: 'created', direction: 'asc', per_page: String(perPage), page: String(page) });
      const issues = await call('GET', `/repos/${repo}/issues?${query}`);
      return issues.map((issue) => ({
        number: issue.number, nodeId: issue.node_id, createdAt: issue.created_at, body: issue.body ?? '', isPull: issue.pull_request !== undefined,
      }));
    },
    /**
     * Deletes an issue for good by its GraphQL id (the REST API cannot; closing is not deleting). GraphQL
     * answers 200 with `errors` when it refuses, so those are thrown too, by their type only. NOT_FOUND is
     * an error as well: GitHub also answers it when the token may not reach the issue, so a missing right
     * must not look like success. Success is only an answer that holds `data.deleteIssue`.
     */
    async deleteIssue(nodeId) {
      const answer = await call('POST', '/graphql', {
        query: 'mutation($id: ID!) { deleteIssue(input: {issueId: $id}) { clientMutationId } }', variables: { id: nodeId },
      });
      const errors = answer.errors ?? [];
      if (errors.length > 0) throw new Error(`GitHub deleteIssue refused: ${errors.map((e) => e.type ?? 'error').join(',')}`);
      if (!answer.data?.deleteIssue) throw new Error('GitHub deleteIssue answered without a result');
    },
    /** Comments on issue [number] in [repo]. */
    async addComment(repo, number, body) {
      await call('POST', `/repos/${repo}/issues/${number}/comments`, { body });
    },
  };
}
