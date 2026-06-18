-- Every request asks for a random one of KEYS keys
local keys = tonumber(os.getenv("KEYS"))
local seeds = 0

function setup(thread)
  seeds = seeds + 1
  thread:set("seed", seeds)
end

function init()
  math.randomseed(seed)
  wrk.method = "POST"
  wrk.headers["Content-Type"] = "application/json"
end

function request()
  return wrk.format(nil, nil, nil, '{"key":"bench:' .. math.random(keys) .. '","tokens":1,"apiKey":"benchmark"}')
end

local answers = {}
function response(status)
  answers[status] = (answers[status] or 0) + 1
  allowed, refused = answers[200] or 0, answers[429] or 0
end

local threads = {}
local setup_seed = setup
function setup(thread)
  setup_seed(thread)
  table.insert(threads, thread)
end

function done(summary, latency)
  local ok, no = 0, 0
  for _, thread in ipairs(threads) do
    ok, no = ok + (thread:get("allowed") or 0), no + (thread:get("refused") or 0)
  end
  local errors = summary.errors
  io.write(string.format("| %d | %.0f %% | %.0f | %.1f ms | %.1f ms | %.1f ms | %d |\n", keys, 100 * ok / summary.requests,
    summary.requests / summary.duration * 1e6, latency:percentile(50) / 1000, latency:percentile(95) / 1000,
    latency:percentile(99) / 1000,
    summary.requests - ok - no + errors.connect + errors.read + errors.write + errors.timeout))
end
