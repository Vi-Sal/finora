try {
  if (localStorage.getItem("finora-language") === "km") {
    document.documentElement.lang = "km";
    document.title = "Finora · គ្មានអ៊ីនធឺណិត";
    document.querySelector("h1").textContent = "អ្នកគ្មានអ៊ីនធឺណិត";
    document.querySelector("p").textContent = "ភ្ជាប់ឡើងវិញដើម្បីចូល Finora និងកត់ត្រាប្រតិបត្តិការ។";
    document.querySelector("a").textContent = "ព្យាយាមម្ដងទៀត";
  }
} catch { /* English fallback if storage is unavailable. */ }
