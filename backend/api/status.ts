export default {
  fetch(request: Request): Response {
    const options = { headers: { "cache-control": "no-store", "allow": "GET" } };
    if (request.method !== "GET") return new Response(null, { ...options, status: 405 });
    return Response.json({ service: "casper", version: 1, status: "ok" }, options);
  }
};
