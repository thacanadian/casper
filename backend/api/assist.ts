import { createAssist } from "../lib/assist.ts";
export default { fetch: createAssist(process.env) };
