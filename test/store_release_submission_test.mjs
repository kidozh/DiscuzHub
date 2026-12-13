import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import test from 'node:test';
import {submitGooglePlay} from '../scripts/submit_google_play.mjs';
const release = {version: '6.0', build: '50', notes: '更新论坛首页。'};
const file = new Blob(['signed bundle']);
const sha256 = createHash('sha256').update('signed bundle').digest('hex');
const packagePath = '/androidpublisher/v3/applications/com.kidozh.discuzhub';
const production = `${packagePath}/tracks/production/releases`;
const edit = `${packagePath}/edits/edit`;

function expectRequests(steps) {
  return async (path, method = 'GET', body) => {
    const step = steps.shift();
    assert.ok(step, `Unexpected ${method} ${path}`);
    const [expectedMethod, expectedPath, response, checkBody] = step;
    assert.equal(method, expectedMethod);
    if (typeof expectedPath === 'string') assert.equal(path, expectedPath);
    else assert.match(path, expectedPath);
    checkBody?.(body);
    return response;
  };
}

test('Play verifies the signed AAB and requires evidence of review after committing the edit', async () => {
  const requests = [
    ['GET', production, {}],
    ['POST', `${packagePath}/edits`, {id: 'edit'}],
    ['GET', `${edit}/tracks/production`, {releases: [{status: 'completed'}]}],
    ['GET', `${edit}/bundles`, {}],
    ['POST', `/upload${edit}/bundles?uploadType=media`, {versionCode: 50, sha256}, body => assert.equal(body, file)],
    ['PUT', `${edit}/tracks/production`, {}, body => {
      assert.deepEqual(body.releases[0].versionCodes, ['50']);
      assert.equal(body.releases[0].status, 'completed');
      assert.equal(body.releases[0].releaseNotes[0].text, release.notes);
    }],
    ['POST', `${edit}:validate`, {}],
    ['POST', `${edit}:commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW`, {id: 'edit'}],
    ['GET', production, {}],
    ['GET', production, {releases: [{
      activeArtifacts: [{versionCode: 50}], releaseLifecycleState: 'RELEASE_LIFECYCLE_STATE_IN_REVIEW',
    }]}],
  ];
  assert.equal(await submitGooglePlay(expectRequests(requests), release, file, {poll: async () => {}}), 'IN_REVIEW');
  assert.equal(requests.length, 0);
});

test('Play refuses to replace another build already in review', async () => {
  const api = expectRequests([['GET', production, {releases: [{
    activeArtifacts: [{versionCode: 49}], releaseLifecycleState: 'RELEASE_LIFECYCLE_STATE_IN_REVIEW',
  }]}]]);
  await assert.rejects(submitGooglePlay(api, release, file), /another unfinished release/);
});
