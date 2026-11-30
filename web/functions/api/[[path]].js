import { createApiHandler } from '../../lib/apiHandler.js';
import { BitTeachingCenterClient } from '../../lib/bitClient.js';
import { BitHttpClient } from '../../lib/bitHttp.js';

const api = createApiHandler({
  clientFactory: () => new BitTeachingCenterClient(new BitHttpClient(async () => false)),
  stateless: true,
});

export async function onRequest(context) {
  return api.handleWebRequest(context.request, {
    stateless: true,
    sessionSecret: context.env?.BIT_SESSION_SECRET || '',
  });
}
