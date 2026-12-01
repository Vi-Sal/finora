import {test,expect} from "@playwright/test";
import {resolve} from "node:path";

test("opens Financial Health from the dashboard and simulates without writing finance records", async({page})=>{
  await page.goto("/__fixture/login");
  for(let i=0;i<4;i++) await page.getByRole("button",{name:"Continue",exact:true}).click();
  await page.getByRole("button",{name:"Open dashboard"}).click();
  await expect(page.getByRole("heading",{name:"Financial Health",exact:true})).toBeVisible();
  await page.getByRole("link",{name:"View details",exact:true}).click();
  await expect(page).toHaveURL(/financial-health$/);
  await expect(page.getByRole("heading",{name:"insufficient data"})).toBeVisible();
  await expect(page.getByRole("heading",{name:"Emergency readiness"})).toBeVisible();
  await page.screenshot({path:resolve("../docs/financial-health-desktop.png"),fullPage:true});
  await page.setViewportSize({width:390,height:844});
  expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);
  await page.screenshot({path:resolve("../docs/financial-health-mobile.png"),fullPage:true});
  await page.getByRole("button",{name:"Simulator",exact:true}).click();
  await page.getByLabel("One-time purchase").fill("0");
  await page.getByRole("button",{name:"Calculate scenario"}).click();
  await expect(page.getByText("Current and projected scores")).toBeVisible();
  await page.getByRole("button",{name:"Reports",exact:true}).click();
  await expect(page.getByText("No finalized monthly reports yet")).toBeVisible();
});
