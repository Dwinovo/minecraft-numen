-- Fishing: cast a rod and reel in what bites.
local M = {}

-- how many of each item you carry, by item id
local function carried()
  local counts = {}
  for _, s in ipairs(minecraft.inv.items()) do
    counts[s.item] = (counts[s.item] or 0) + s.count
  end
  return counts
end

-- what you carry now beyond before (a carried() taken earlier), one {item, count} per item
local function gained(before)
  local out = {}
  for item, count in pairs(carried()) do
    if count > (before[item] or 0) then
      out[#out + 1] = {item = item, count = count - (before[item] or 0)}
    end
  end
  table.sort(out, function(a, b) return a.item < b.item end)
  return out
end

-- your own line: the bobber that is yours, in full (as minecraft.scan.entity returns it); nil when no line is out
local function own_line()
  for _, e in ipairs(minecraft.scan.entities({radius = 33})) do
    if e.owner == "you" then
      local seen = minecraft.scan.entity(e)
      if seen.details.fishing then
        return seen
      end
    end
  end
end

---Catch one thing with a fishing rod, from where you stand: right-click the water cell with the rod to cast
---(minecraft.use.block), watch the bobber (minecraft.time.watch, its details.fishing) until it lies in water and then
---until a fish bites, reel in at the bite (minecraft.use.item) and return what came into your pack. One cast per call; a
---line of yours still out from before is reeled in first. It does not pick where to stand or which water: stand with
---the water cell within reach (about 4 blocks) and a clear line to it, since a click on a cell out of reach walks you
---up to it, into the water when that is the way. A bobber that does not come to rest in water within 5 seconds (it
---landed on the shore, hit a block, or caught on an entity) raises failed; no bite within opts.timeout seconds
---(default 90) raises timeout; both reel the line in first. A catch that did not reach you is not in the result: it
---lies where it landed, where minecraft.scan.entities("item") lists it and minecraft.move.walk(item) picks it up. A stop
---while it waits ends the program with the line still out; it shows around you as a fishing bobber of yours until you
---reel it in (minecraft.use.item) or put the rod away.
---@param water Pos|Block The water cell to cast at.
---@param opts? {item?: string, timeout?: number} item = the rod to cast with (default minecraft:fishing_rod); timeout = how long to wait for a bite, in seconds (default 90).
---@return {item: string, count: integer}[] caught
function M.fish(water, opts)
  opts = opts or {}
  local rod = opts.item or "minecraft:fishing_rod"
  local patience = opts.timeout or 90
  if own_line() then
    minecraft.use.item({item = rod})
  end
  local before = carried()
  minecraft.use.block(water, {item = rod})
  local bobber = own_line()
  if not bobber then
    raise("failed", "the click cast no line", "minecraft.work.fish takes a water cell within reach and a fishing rod you carry")
  end
  -- watch the bobber until its line is as wanted, for seconds at most; what the line is doing then
  local function watch(wanted, seconds)
    local ok, seen = pcall(minecraft.time.watch, bobber, {fishing = wanted}, {timeout = seconds})
    if not ok and seen.kind == "not_found" then
      raise("failed", "the line is gone: the game takes the bobber in once you no longer hold the rod or are over 32 "
          .. "blocks from it")
    elseif not ok then
      error(seen, 0)
    end
    return seen.details.fishing
  end
  local function reel_in_and_raise(kind, message, hint)
    minecraft.use.item({item = rod})
    raise(kind, message, hint)
  end
  local line = watch({in_water = true}, 5)
  if line.hooked then
    reel_in_and_raise("failed", "the bobber caught on " .. line.hooked .. " instead of coming to rest in water",
        "cast again, clear of it")
  end
  if not line.in_water then
    reel_in_and_raise("failed", "the bobber did not come to rest in water",
        "cast at a water cell within reach, with nothing between you and it")
  end
  line = watch({bite = true}, patience)
  if not line.bite then
    reel_in_and_raise("timeout", "no bite in " .. patience .. " seconds")
  end
  minecraft.use.item({item = rod})
  -- the catch flies from the bobber to you: look for it in your pack for up to 3 seconds
  local caught = gained(before)
  for _ = 1, 6 do
    if #caught > 0 then
      break
    end
    minecraft.time.wait(0.5)
    caught = gained(before)
  end
  return caught
end

return M
