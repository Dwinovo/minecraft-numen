-- What she does by putting the minecraft functions together: heading out, fishing, clearing hostiles, making, smelting, giving and waiting.
local M = {}

-- Going places: head out in a direction until something turns up.
do

local COMPASS = {north = {0, -1}, south = {0, 1}, east = {1, 0}, west = {-1, 0}}

-- seconds of walking are counted as the distance covered at about this many blocks per second
local SPEED = 5

---Head out a hop at a time, calling until_ after each hop, until it returns something or about seconds of walking are
---used up (counted as the distance covered at about 5 blocks per second). Each hop is a minecraft.walk to within 4 blocks
---of the column hop blocks further on; a hop that can't be made raises its error as it is, and so does a hop that gets
---nowhere (no_path).
---@param dir string|Pos "north", "south", "east", "west", or a Pos to head toward.
---@param opts table until_ = a function called after each hop (whatever it returns other than nil or false stops the walk and is returned); seconds = about how long to walk (default 60); hop = blocks per hop (default 16).
---@return any found What until_ returned, or nil when the time ran out first.
function M.explore(dir, opts)
  local check, seconds, hop = opts.until_, opts.seconds or 60, opts.hop or 16
  if type(check) ~= "function" then
    raise("bad_argument", "minecraft.explore needs until_ = a function to call after each hop",
        "minecraft.explore(\"north\", {until_ = function() return minecraft.find_block(\"iron_ore\") end})")
  end
  local dx, dz
  if type(dir) == "string" then
    local d = COMPASS[dir]
    if d == nil then
      raise("bad_argument", "dir is north, south, east, west or a Pos; got \"" .. dir .. "\"",
          "minecraft.explore(\"north\", opts)")
    end
    dx, dz = d[1], d[2]
  else
    local here = minecraft.self().pos
    dx, dz = dir.x - here.x, dir.z - here.z
    local len = math.sqrt(dx * dx + dz * dz)
    if len < 1 then
      raise("bad_argument", "that Pos is where you stand: there is no direction to head", nil)
    end
    dx, dz = dx / len, dz / len
  end
  local walked = 0
  while walked < seconds do
    local here = minecraft.self().pos
    minecraft.walk({x = math.floor(here.x + dx * hop), z = math.floor(here.z + dz * hop)}, 4)
    local there = minecraft.self().pos
    local moved = math.sqrt((there.x - here.x) ^ 2 + (there.z - here.z) ^ 2)
    if moved < 1 then
      raise("no_path", "can't get any further that way from " .. math.floor(here.x) .. " " .. math.floor(here.y)
          .. " " .. math.floor(here.z), nil)
    end
    walked = walked + moved / SPEED
    local found = check()
    if found then
      return found
    end
  end
  return nil
end
end

-- Fishing: cast a rod and reel in what bites.
do

-- how many of each item you carry, by item id
local function carried()
  local counts = {}
  for _, s in ipairs(minecraft.items()) do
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

-- your own line: the bobber that is yours, in full (as minecraft.entity returns it; only a bobber has bite); nil when no line is out
local function own_line()
  for _, e in ipairs(minecraft.entities({radius = 33})) do
    if e.owner == "you" then
      local seen = minecraft.entity(e)
      if seen.bite ~= nil then
        return seen
      end
    end
  end
end

---Catch one thing with a fishing rod, from where you stand: right-click the water cell with the rod to cast
---(minecraft.use_block), watch the bobber (minecraft.watch, its in_water and bite) until it lies in water and then
---until a fish bites, reel in at the bite (minecraft.use_item) and return what came into your pack. One cast per call; a
---line of yours still out from before is reeled in first. It does not pick where to stand or which water: stand with
---the water cell within reach (about 4 blocks) and a clear line to it; out of reach it raises out_of_reach and casts
---nothing. A bobber that does not come to rest in water within 5 seconds (it
---landed on the shore, hit a block, or caught on an entity) raises failed; no bite within opts.timeout seconds
---(default 90) raises timeout; both reel the line in first. A catch that did not reach you is not in the result: it
---lies where it landed, where minecraft.entities("item") lists it and minecraft.walk(item) picks it up. A stop
---while it waits ends the program with the line still out; it shows around you as a fishing bobber of yours until you
---reel it in (minecraft.use_item) or put the rod away.
---@param water Pos|Block The water cell to cast at.
---@param opts? {item?: string, timeout?: number} item = the rod to cast with (default minecraft:fishing_rod); timeout = how long to wait for a bite, in seconds (default 90).
---@return {item: string, count: integer}[] caught
function M.fish(water, opts)
  opts = opts or {}
  local rod = opts.item or "minecraft:fishing_rod"
  local patience = opts.timeout or 90
  if own_line() then
    minecraft.use_item({item = rod})
  end
  local before = carried()
  minecraft.use_block(water, {item = rod})
  local bobber = own_line()
  if not bobber then
    raise("failed", "the click cast no line", "minecraft.fish takes a water cell within reach and a fishing rod you carry")
  end
  -- watch the bobber until its line is as wanted, for seconds at most; the bobber as it is then
  local function watch(wanted, seconds)
    local ok, seen = pcall(minecraft.watch, bobber, wanted, {timeout = seconds})
    if not ok and seen.kind == "not_found" then
      raise("failed", "the line is gone: the game takes the bobber in once you no longer hold the rod or are over 32 "
          .. "blocks from it")
    elseif not ok then
      error(seen, 0)
    end
    return seen
  end
  local function reel_in_and_raise(kind, message, hint)
    minecraft.use_item({item = rod})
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
  minecraft.use_item({item = rod})
  -- the catch flies from the bobber to you: look for it in your pack for up to 3 seconds
  local caught = gained(before)
  for _ = 1, 6 do
    if #caught > 0 then
      break
    end
    minecraft.wait(0.5)
    caught = gained(before)
  end
  return caught
end
end

-- Clearing hostiles: fight the hostile mobs around you one at a time.
do

---Attack every hostile mob within radius blocks of you, nearest first, one minecraft.attack each, until none is left.
---One that is gone before the fight starts (not_found: it died or despawned since the scan) is skipped; any other
---failure of a fight (it got away, you could not reach it) raises that error as it is.
---@param radius? integer How far to look, default 16.
---@return integer fights How many fights it started.
function M.clear_hostiles(radius)
  radius = radius or 16
  local fights = 0
  local gone = {}
  while true do
    local foe = nil
    for _, e in ipairs(minecraft.entities("hostile", {radius = radius})) do
      if not gone[e.id] then
        foe = e
        break
      end
    end
    if foe == nil then
      return fights
    end
    local ok, err = pcall(minecraft.attack, foe)
    if ok then
      fights = fights + 1
    elseif err.kind == "not_found" then
      gone[foe.id] = true
    else
      error(err, 0)
    end
  end
end
end

-- Making, smelting and giving: the inv functions put together with walks, crafting tables and furnaces.
do

local function id(item)
  return item:find(":") and item or "minecraft:" .. item
end

-- a free cell beside you to put a block down on: air, with something solid under it
local function beside()
  local me = minecraft.self().pos
  local x, y, z = math.floor(me.x), math.floor(me.y), math.floor(me.z)
  for _, d in ipairs({{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}}) do
    local cell = {x = x + d[1], y = y, z = z + d[2]}
    if minecraft.block(cell).is_air and minecraft.block({x = cell.x, y = y - 1, z = cell.z}).is_solid then
      return cell
    end
  end
  raise("failed", "no free cell beside you to put a crafting table down on", "step onto open ground and try again")
end

-- the cell of a crafting table within reach: the nearest within 16 blocks, walked up to when it is out of reach, or one
-- you carry put down beside you
local function table_cell()
  local found = minecraft.find_block("minecraft:crafting_table", {radius = 16})
  if found then
    if not minecraft.block(found).in_reach then
      minecraft.walk(found, 4)
    end
    return found
  end
  if minecraft.count("minecraft:crafting_table") == 0 then
    raise("not_found", "no crafting table within 16 blocks and none in your pack",
        "minecraft.make(\"minecraft:crafting_table\") makes one from 4 planks")
  end
  local cell = beside()
  minecraft.build({{name = "minecraft:crafting_table", pos = cell}})
  return cell
end

---Make count of item (default 1): pick a crafting recipe you have the materials for (minecraft.recipes), and craft it
---with minecraft.craft until there are enough. A 2x2 recipe crafts in your own grid; a 3x3 one at the nearest crafting
---table within 16 blocks (it walks up to it, minecraft.walk), else at one you carry put down beside you. Short of materials
---for every recipe raises no_material with the shortfall of the nearest one (err.data.missing); no crafting recipe at
---all raises not_found. A craft that fails raises its error, which says how many were made before it.
---@param item string
---@param count? integer
---@return integer made How many it made.
function M.make(item, count)
  item = id(item)
  count = count or 1
  local recipe, closest = nil, nil
  for _, r in ipairs(minecraft.recipes(item).recipes) do
    if r.category == "minecraft:crafting" and r.grid > 0 then
      if not r.missing then
        recipe = r
        break
      end
      if not closest or #r.missing < #closest.missing then
        closest = r
      end
    end
  end
  if not recipe then
    if closest then
      raise("no_material", "not enough materials for " .. item .. " — missing: " .. table.concat(closest.missing, ", "),
          nil, {missing = closest.missing})
    end
    raise("not_found", "no crafting recipe makes " .. item, "minecraft.recipes(\"" .. item .. "\") shows how it is made")
  end
  local at = recipe.grid == 3 and table_cell() or nil
  local made = 0
  while made < count do
    local ok, got = pcall(minecraft.craft, recipe.id, {count = count - made, at = at})
    if not ok then
      got.message = "made " .. made .. " of " .. count .. " " .. item .. ", then: " .. got.message
      error(got, 0)
    end
    made = made + got.crafted
  end
  return made
end

---Smelt count of item (all you carry by default) in a furnace, blast furnace or smoker within reach of where you stand
---(it does not walk; out of reach raises out_of_reach): put the item in
---(minecraft.furnace_input) and opts.fuel (minecraft.furnace_fuel, default minecraft:coal, one per 8 items), then stand by and
---take out what is cooked every 2 seconds (minecraft.furnace_take) until count items have come out. It stops waiting when
---nothing new has come out for opts.patience seconds (default 15): the fuel ran out or the item does not cook.
---@param furnace Pos|Block
---@param item string
---@param count? integer
---@param opts? {fuel?: string, patience?: number}
---@return integer took How many items it took out.
function M.smelt(furnace, item, count, opts)
  item = id(item)
  opts = opts or {}
  count = count or minecraft.count(item)
  if count == 0 then
    raise("no_material", "you carry no " .. item .. " to smelt")
  end
  count = minecraft.furnace_input(furnace, item, count)
  minecraft.furnace_fuel(furnace, id(opts.fuel or "minecraft:coal"), math.ceil(count / 8))
  local took, idle = 0, 0
  while took < count and idle < (opts.patience or 15) do
    minecraft.wait(2)
    local got = 0
    for _, s in ipairs(minecraft.furnace_take(furnace)) do
      got = got + s.count
    end
    took = took + got
    idle = got > 0 and 0 or idle + 2
  end
  return took
end

---Give count of item (all you carry by default) to a player or another entity: walk within 2 blocks of them
---(minecraft.walk with a distance of 2) and drop it there for them to pick up.
---@param target Entity|Pos Who gets it (an Entity from minecraft.entities, or where they stand).
---@param item string
---@param count? integer
---@return integer dropped How many it dropped.
function M.give(target, item, count)
  minecraft.walk(target.pos or target, 2)
  if count then
    return minecraft.drop(id(item), {count = count}).dropped
  end
  return minecraft.drop(id(item)).dropped
end
end

-- Waiting for something to come true: look, and if it is not there yet, minecraft.wait a little and look again.
do

---Wait until ready() returns true, checking every opts.every seconds (default 1). Raises timeout after opts.timeout
---seconds (default 60) without it; a stopped wait raises interrupted, as minecraft.wait does. Returns the seconds it
---took.
---@param ready fun(): boolean
---@param opts? {every?: number, timeout?: number}
---@return number
function M.wait_until(ready, opts)
  opts = opts or {}
  local every, timeout, waited = opts.every or 1, opts.timeout or 60, 0
  while not ready() do
    if waited >= timeout then
      raise("timeout", "still not ready after " .. waited .. " seconds")
    end
    waited = waited + minecraft.wait(every)
  end
  return waited
end
end

-- A named material order persists in the world. Each run has a fixed work budget.
do
local function bounded(value, default, cap)
  if value == nil then return default end
  if type(value) ~= "number" or value < 1 or value > cap or value % 1 ~= 0 then
    raise("bad_argument", "expected a whole number from 1 to " .. cap)
  end
  return value
end

local ore_names = {
  ["minecraft:raw_iron"]="iron_ore", ["minecraft:raw_copper"]="copper_ore",
  ["minecraft:raw_gold"]="gold_ore", ["minecraft:coal"]="coal_ore",
  ["minecraft:diamond"]="diamond_ore"
}
local function no_danger()
  if #minecraft.entities("hostile", {radius=8}) > 0 then
    raise("failed", "hostiles nearby, inspect the area before resuming")
  end
end

local function approach(pos)
  local p = minecraft.self().pos
  if (p.x-pos.x-0.5)^2 + (p.y-pos.y)^2 + (p.z-pos.z-0.5)^2 > 9 then
    minecraft.walk(pos, 2)
    no_danger()
  end
end

local function same_step(a,b)
  return a.action == b.action and a.item == b.item and a.amount == b.amount
    and a.at.x == b.at.x and a.at.y == b.at.y and a.at.z == b.at.z
end

local function mine_one(name, phase)
  local ore = ore_names[phase.item]
  if not ore or phase.review.empty_slots < 1 then raise("failed","check material and free a slot") end
  local nearby = minecraft.find_blocks({"minecraft:" .. ore, "minecraft:deepslate_" .. ore}, {radius=5,count=16})
  for _, cell in ipairs(nearby) do
    local block = minecraft.block(cell.pos)
    if block.name == cell.name and block.in_reach and minecraft.sight(cell.pos).visible
        and minecraft.ore_ready(cell.pos) then
      no_danger()
      if not same_step(phase, minecraft.order_step(name)) then return end
      local dug = minecraft.dig(cell)
      if dug.dug ~= 1 then raise("failed", "ore was not mined") end
      for _, drop in ipairs(dug.on_ground or {}) do
        if drop.item == phase.item then
          no_danger()
          local ok, err = pcall(minecraft.walk, drop)
          if not ok and err.kind ~= "not_found" then error(err, 0) end
        end
      end
      local after = minecraft.order_step(name)
      if after.action == "mine" and after.item == phase.item and after.on_hand <= phase.on_hand then
        raise("failed","no confirmed pickup, check the ore and backpack")
      end
      return
    end
  end
  raise("failed","no visible reachable matching ore with a usable pickaxe", "approach approved ore or prepare a tool")
end

---Resume a saved order. One step is one trip and station action, one ore or a five second wait.
---Travel uses minecraft.walk (may dig or build under the owner's rules). Use only at an approved work site.
---Return the latest phase. Only done with review.verified means a proven delivery. Need or changed stops here.
---@param name string Exact order name in this dimension.
---@param steps? integer Maximum steps, 1 to 128, default 1.
---@return table phase Next action, item, amount, destination and real inventory review.
function M.run_order(name, steps)
  local limit = bounded(steps, 1, 128)
  local phase = minecraft.order_step(name)
  for _ = 1, limit do
    local action = phase.action
    if action == "done" or action == "changed" or action == "need" then return phase end
    no_danger()
    if action == "wait" then
      minecraft.wait(5)
    elseif action == "mine" then
      mine_one(name, phase)
    elseif action == "smelt" or action == "fuel" or action == "take"
        or action == "craft" or action == "deposit" then
      approach(phase.at)
      local current = minecraft.order_step(name)
      if not same_step(phase, current) then return current end
      if minecraft.order_station(name) <= 0 then raise("failed", "no verified transfer or craft") end
    else
      raise("failed", "unknown order action")
    end
    phase = minecraft.order_step(name)
  end
  return phase
end

end

return M
