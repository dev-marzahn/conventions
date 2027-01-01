import { createServer } from "node:http";

const USER = { id: 1, login: "bot", full_name: "bot", email: "bot@example.com" };

const giteaRepo = ({ name, dir }) => ({
  id: 1,
  full_name: name,
  default_branch: "main",
  clone_url: `file://${dir}`,
  allow_squash_merge: true,
  has_pull_requests: true,
  owner: USER,
  permissions: { admin: true, pull: true, push: true },
});

const releaseNode = ({ tag }, index) => ({
  version: tag,
  releaseTimestamp: "2026-01-01T00:00:00Z",
  isDraft: false,
  isPrerelease: false,
  url: `https://example.com/${tag}`,
  id: index,
  name: tag,
  description: "",
});

const releasePage = (releases) => ({
  data: {
    repository: {
      isRepoPrivate: false,
      payload: { nodes: releases.map(releaseNode), pageInfo: { hasNextPage: false, endCursor: null } },
    },
  },
});

const releaseWithAssets = ({ tag, assets }, url) => ({
  tag_name: tag,
  assets: Object.entries(assets).map(([name, text]) => ({
    name,
    size: text.length,
    browser_download_url: `${url}/assets/${tag}/${name}`,
  })),
});

function answers({ app, preset, releases }, url) {
  return {
    "/default.json": preset,
    "/api/v1/version": { version: "1.24.0" },
    "/api/v1/user": USER,
    [`/api/v1/repos/${app.name}`]: giteaRepo(app),
    [`/api/v1/repos/${app.name}/pulls`]: [],
    "/api/graphql": releasePage(releases),
    ...Object.fromEntries(
      releases.flatMap((release) => [
        [`/api/v3/repos/${release.repo}/releases/tags/${release.tag}`, releaseWithAssets(release, url)],
        ...Object.entries(release.assets).map(([name, text]) => [`/assets/${release.tag}/${name}`, text]),
      ]),
    ),
  };
}

export async function serveForge(content) {
  const server = createServer((request, response) => {
    const url = `http://${request.headers.host}`;
    const answer = answers(content, url)[new URL(request.url, url).pathname];
    if (answer === undefined) response.statusCode = 404;
    response.setHeader("Content-Type", typeof answer === "string" ? "text/plain" : "application/json");
    response.end(typeof answer === "string" ? answer : JSON.stringify(answer ?? { message: "Not Found" }));
  });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  return server;
}
