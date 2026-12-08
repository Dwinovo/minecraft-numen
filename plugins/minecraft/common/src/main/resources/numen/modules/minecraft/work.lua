-- Picking up, digging out and fishing: walk onto the dropped items lying around, dig out a cluster, cast a rod and
-- reel in what bites.
local M = {}

---Pick up the dropped items around you, nearest first, walking up to each with minecraft.move.walk(item.id): to where the pickup
---reaches the item itself (an entity), not into the cell its coordinates round to (an item resting on a ledge's edge rounds
---to the empty cell beside it). Given items (Items of
---minecraft.scan.entities), it goes only after those of them still lying around. A fresh drop cannot be picked up for
---a few ticks (its pickup_delay): standing by it, it walks up to it again until it is taken. An item with no way to it
---(minecraft.move.walk fails with no_path) is passed over and the rest are picked up; at the end the ones passed over raise
---no_path, with them in err.data.left. An item still there after walking onto it with no delay left (a full pack, or
---a spot you cannot stand in) raises failed; any other error of a walk stops here as it is.
---@param opts? table items = only these (anything with an id: Items of minecraft.scan.entities); radius = how far to look (default 8, or 64 with items).
---@return integer picked How many items it walked onto that are gone now.
function M.collect(opts)
  opts = opts or {}
  local wanted = nil
  if opts.items then
    wanted = {}
    for _, item in ipairs(opts.items) do
      if item.id then
        wanted[item.id] = true
      end
    end
  end
  local radius = opts.radius or (wanted and 64 or 8)
  local walked = {}
  -- the pickup happens on the tick after the delay reaches 0: seen at 0 once is still on its way, seen at 0 twice stays
  local due = {}
  local unreachable = {}
  while true do
    local items = {}
    for _, item in ipairs(minecraft.scan.entities("item", {radius = radius})) do
      if not unreachable[item.id] and (wanted == nil or wanted[item.id]) then
        items[#items + 1] = item
      end
    end
    if #items == 0 then
      local picked = 0
      for _, n in pairs(walked) do
        picked = picked + n
      end
      local left = {}
      for _, item in pairs(unreachable) do
        left[#left + 1] = item
      end
      if #left > 0 then
        raise("no_path", "picked up " .. picked .. " item(s); no way to the " .. #left .. " left, the nearest "
            .. left[1].item .. " x" .. left[1].count, string.format("minecraft.move.walk(%q)", left[1].id),
            {picked = picked, left = left})
      end
      return picked
    end
    local item = items[1]
    if walked[item.id] and item.pickup_delay == 0 then
      if due[item.id] then
        raise("failed", item.item .. " x" .. item.count .. " is still there after walking onto it: a full pack, or a "
            .. "spot you cannot stand in", nil, {item = item})
      end
      due[item.id] = true
    end
    if item.pickup_delay > 100 then
      raise("failed", item.item .. " x" .. item.count .. " cannot be picked up for another " .. item.pickup_delay
          .. " ticks", nil, {item = item})
    end
    local ok, err = pcall(minecraft.move.walk, item.id)
    if ok then
      walked[item.id] = item.count
    elseif err.kind == "no_path" then
      unreachable[item.id] = item
    elseif err.kind == "not_found" then
      -- taken (by her, on the way) or gone while she walked: the next look at the ground decides what is left
    else
      error(err, 0)
    end
  end
end

---Dig out one cluster: minecraft.work.dig walks up to what is out of reach and digs it (standing where the hand reaches the
---most of what is left), what it digs out going straight into your inventory, and again until none of it is left. When
---something it dug out did not fit in the inventory it stops and raises failed, with what stayed on the ground in
---err.data.on_ground. A round that digs nothing raises failed with what is left; a dig that can't get there or is refused
---raises its error as it is. It takes the cluster and no options; to dig a limited number of cells, use minecraft.work.dig
---with count.
---@param cluster Cluster|Cells What to dig: a cluster minecraft.scan.blocks found, as it is (or Cells, or a list of Blocks).
---@return integer dug How many cells it dug.
function M.mine(cluster)
  local dug = 0
  while true do
    local r = minecraft.work.dig(cluster)
    dug = dug + r.dug
    if #r.on_ground > 0 then
      local first = r.on_ground[1]
      raise("failed", "dug " .. dug .. " cell(s); your inventory is full: " .. first.item .. " x" .. first.count
          .. " and what else did not fit stayed on the ground",
          "make room (minecraft.inv.drop, or minecraft.container.put into a chest), then minecraft.work.collect() picks them up",
          {dug = dug, left = r.left, on_ground = r.on_ground})
    end
    if r.left == 0 then
      return dug
    end
    if r.dug == 0 then
      raise("failed", "dug nothing this round and " .. r.left .. " cell(s) of it are left", nil,
          {left = r.left, nearest = r.nearest})
    end
  end
end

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
---lies where it landed, for minecraft.work.collect. A stop while it waits ends the program with the line still out; it
---shows around you as a fishing bobber of yours until you reel it in (minecraft.use.item) or put the rod away.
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
