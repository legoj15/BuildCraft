---
navigation:
  title: "钻石 FE 管道"
  parent: contents/power/pipe_rf.md
  position: 37
  icon: buildcraftunofficial:pipe_diamond_rf
item_ids:
  - buildcraftunofficial:pipe_diamond_rf
---

# 钻石 FE 管道

<ItemImage id="buildcraftunofficial:pipe_diamond_rf" scale="2" float="right" />

现存最强的导管，还配有与之相称的阀门。

<Row>
<RecipesFor id="buildcraftunofficial:pipe_diamond_rf" fallbackText="" />
</Row>

## 管道机制

钻石 FE 管道默认最多可承载 2,560 FE/t——这是所有 FE 管道中最高的速率——并且和铁质 FE 管道一样，充当限流器。用扳手右击它，即可让上限在七个档位间循环切换，从全速一直降到零，因此即使是最大的线路也能得到精确计量。上限调为零的管道上的对接站不会为机器人充电，直到上限再次调高。

当前限制值会显示在管道上，而且每次更改时都会通过屏幕消息予以确认。Forge 能量由木质 FE 管道送入管网。

- [木质 FE 管道](./wood_rf.md)

## 门控

放置在管道上的门可以利用“设置能量限制”动作自动设置相同的限制值，根据任意触发条件来切换上限。

- [Set Power Limit](../concept/set_power_limit.md)

**用于合成:** <ItemLink id="buildcraftunofficial:pipe_diamond_power" />
